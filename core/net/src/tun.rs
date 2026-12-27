//! The tunnel's file descriptor, which `VpnService.Builder.establish()` returns non-blocking: one read
//! is one IP packet from an app, one write gives one packet to an app.
//!
//! A tunnel set up again with the same addresses, on the VPN network Android kept, is handed to the
//! running engine (ADR 0044, unit 12b): its descriptor takes the old one's place for the engine's one
//! reader and for every writer, each of which takes the descriptor in place when it reads or writes.
//! Android resets the old interface before the network part can hand the new one over, and a tun device whose
//! interface is down refuses writes (`EIO`): a task's write refused so waits a moment for the new one.

/// Whether a write the tunnel refused with `error` could go to a tunnel set up again: a tun device
/// refuses writes with `EIO` while its interface is down, as Android leaves the old one between its
/// reset and the swap, and with `EBADFD` once its file is no longer attached to a device. Any other
/// error, in practice `ENOMEM` or `ENOBUFS` under memory pressure, a new tunnel does not cure, and
/// waiting for one would only hold its writer up.
#[must_use]
pub fn cured_by_another(error: &io::Error) -> bool {
    matches!(
        error.raw_os_error(),
        Some(nix::libc::EIO | nix::libc::EBADFD)
    )
}

use std::fs::File;
use std::io::{self, Read, Write};
use std::os::fd::{AsFd, OwnedFd};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use nix::poll::{PollFd, PollFlags, PollTimeout, poll};
use tokio::io::unix::AsyncFd;
use tokio::sync::Notify;

/// The tunnel, registered with the engine's event loop.
pub struct Tun {
    /// The descriptor in place. The engine's tasks share one thread, so the lock is never contended; it
    /// is held only to clone or replace what it holds.
    fd: Mutex<Arc<AsyncFd<File>>>,
    /// Woken when another descriptor takes the place of the one in place: a write waiting for the old
    /// one to take a packet goes to the new one instead.
    replaced: Notify,
    /// How long a write the descriptor refuses waits for another to take its place ([`Tun::send`]).
    gap: Duration,
    /// Tests only: the descriptor whose writes fail at once, and the error they fail with. Only a tun
    /// device whose interface is down refuses writes with `EIO`, which a unit test cannot make.
    #[cfg(test)]
    refusing: Mutex<Option<(std::sync::Weak<AsyncFd<File>>, i32)>>,
}

/// Registers the descriptor with tokio. Needs a tokio runtime with IO enabled.
// `AsyncFd::new` is deprecated for types that only borrow a descriptor; the `File` here owns it, so the
// descriptor cannot close under tokio. Its successor, `register`, is unsafe (ADR 0006).
#[allow(deprecated)]
fn register(fd: OwnedFd) -> io::Result<AsyncFd<File>> {
    AsyncFd::new(File::from(fd))
}

impl Tun {
    /// Wraps the descriptor, which must be non-blocking. Needs a tokio runtime with IO enabled.
    ///
    /// # Errors
    /// When tokio cannot register the descriptor.
    pub fn new(fd: OwnedFd) -> io::Result<Self> {
        Self::waiting(fd, Duration::ZERO)
    }

    /// As [`Tun::new`], with writes the descriptor refuses waiting up to `gap` for another to take its
    /// place ([`Tun::send`]).
    ///
    /// # Errors
    /// When tokio cannot register the descriptor.
    pub fn waiting(fd: OwnedFd, gap: Duration) -> io::Result<Self> {
        Ok(Self {
            fd: Mutex::new(Arc::new(register(fd)?)),
            replaced: Notify::new(),
            gap,
            #[cfg(test)]
            refusing: Mutex::new(None),
        })
    }

    /// Tests only: every write to the descriptor in place now fails with `errno`, as a tun device
    /// whose interface is down fails them with `EIO`; one that takes its place takes writes again.
    #[cfg(test)]
    pub(crate) fn refuse_writes(&self, errno: i32) {
        let refused = Arc::downgrade(&self.current());
        *self.refusing.lock().unwrap_or_else(PoisonError::into_inner) = Some((refused, errno));
    }

    /// Tests only: the error a write to `fd` fails with at once, if it is the descriptor refused.
    #[cfg(test)]
    fn refusal(&self, fd: &Arc<AsyncFd<File>>) -> Option<io::Error> {
        let refusing = self.refusing.lock().unwrap_or_else(PoisonError::into_inner);
        let (refused, errno) = refusing.as_ref()?;
        std::ptr::eq(refused.as_ptr(), Arc::as_ptr(fd))
            .then(|| io::Error::from_raw_os_error(*errno))
    }

    /// Whether a write the descriptor refuses waits for another ([`Tun::send`]).
    #[must_use]
    pub fn waits(&self) -> bool {
        !self.gap.is_zero()
    }

    fn current(&self) -> Arc<AsyncFd<File>> {
        Arc::clone(&self.fd.lock().unwrap_or_else(PoisonError::into_inner))
    }

    /// Reads one packet into `buffer`, waiting until one is there. Returns its length; 0 means the
    /// tunnel was closed. The engine's event loop is the one reader, and it replaces the descriptor
    /// itself, after dropping this read: a read never waits on a descriptor replaced.
    ///
    /// # Errors
    /// When the descriptor fails.
    pub async fn recv(&self, buffer: &mut [u8]) -> io::Result<usize> {
        let fd = self.current();
        loop {
            let mut guard = fd.readable().await?;
            if let Ok(result) = guard.try_io(|inner| inner.get_ref().read(buffer)) {
                return result;
            }
        }
    }

    /// Reads one more packet if one is there at once, without waiting: after a wake-up, the engine
    /// reads what has queued up before it waits again (docs/VPN.md, "batched reads").
    ///
    /// # Errors
    /// `WouldBlock` when no packet is there, or when the descriptor fails.
    pub fn try_recv(&self, buffer: &mut [u8]) -> io::Result<usize> {
        self.current().get_ref().read(buffer)
    }

    /// Whether a packet waits to be read.
    #[must_use]
    pub fn has_more(&self) -> bool {
        let fd = self.current();
        let mut fds = [PollFd::new(fd.get_ref().as_fd(), PollFlags::POLLIN)];
        poll(&mut fds, PollTimeout::ZERO).is_ok_and(|n| n > 0)
    }

    /// Writes one packet, waiting until the descriptor takes it, as [`Tun::send_once`] does. One the
    /// descriptor refuses as a tunnel set up again would not ([`cured_by_another`]) waits up to the gap
    /// given to [`Tun::waiting`] for another to take its place, and goes to that one; with none by then,
    /// it fails as before. Android resets the old interface before the network part hands the engine the new tunnel
    /// (ADR 0044, unit 12b), and a tun device whose interface is down refuses writes (`EIO`): an answer
    /// written in between reaches the app through the new tunnel rather than being lost. Any other
    /// refusal fails at once. Only for the engine's tasks: a wait here holds up the caller.
    ///
    /// # Errors
    /// When the descriptor fails, and no other takes its place within the gap.
    pub async fn send(&self, packet: &[u8]) -> io::Result<usize> {
        // Made before the first try, so that a replacement from then on ends the wait below.
        let replaced = self.replaced.notified();
        let tried = self.current();
        match self.send_once(packet).await {
            Err(error) if self.waits() && cured_by_another(&error) => {
                if !Arc::ptr_eq(&tried, &self.current()) {
                    return self.send_once(packet).await;
                }
                tokio::select! {
                    biased;
                    () = replaced => self.send_once(packet).await,
                    () = tokio::time::sleep(self.gap) => Err(error),
                }
            }
            sent => sent,
        }
    }

    /// Writes one packet, waiting until the descriptor takes it. A write waiting when the descriptor is
    /// replaced goes to the new one, and lets go of the old one, which can then close: the old
    /// interface is down by then (Android resets it), and would refuse it.
    ///
    /// # Errors
    /// When the descriptor fails.
    pub async fn send_once(&self, packet: &[u8]) -> io::Result<usize> {
        loop {
            // Made before the descriptor is taken, so that any replacement from then on wakes it.
            let replaced = self.replaced.notified();
            let fd = self.current();
            tokio::select! {
                // A replacement first, when both have come.
                biased;
                () = replaced => {}
                guard = fd.writable() => {
                    let mut guard = guard?;
                    #[cfg(test)]
                    if let Some(refusal) = self.refusal(&fd) {
                        return Err(refusal);
                    }
                    if let Ok(result) = guard.try_io(|inner| inner.get_ref().write(packet)) {
                        return result;
                    }
                }
            }
        }
    }

    /// Puts `fd`, which must be non-blocking, in the place of the descriptor, for the reader and every
    /// writer from now on, and gives back the one it replaced, still open, so that what was queued on
    /// it can be read before it closes. Needs a tokio runtime with IO enabled.
    ///
    /// # Errors
    /// When tokio cannot register `fd`, which is closed then; the descriptor in place stays.
    pub fn replace(&self, fd: OwnedFd) -> io::Result<Replaced> {
        let new = Arc::new(register(fd)?);
        let old = std::mem::replace(
            &mut *self.fd.lock().unwrap_or_else(PoisonError::into_inner),
            new,
        );
        self.replaced.notify_waiters();
        Ok(Replaced(old))
    }
}

/// A descriptor of the tunnel that another took the place of ([`Tun::replace`]). Dropping it closes
/// it, exactly once, since it owns the descriptor: then, or as soon as the last write that was waiting
/// on it, which the replacement woke, has gone to the new one.
pub struct Replaced(Arc<AsyncFd<File>>);

impl Replaced {
    /// Reads one packet still queued on it, without waiting.
    ///
    /// # Errors
    /// `WouldBlock` when none is left, or when the descriptor fails.
    pub fn try_recv(&self, buffer: &mut [u8]) -> io::Result<usize> {
        self.0.get_ref().read(buffer)
    }
}
