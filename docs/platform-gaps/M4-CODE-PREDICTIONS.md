# M4's predictions from AOSP's code, as they were written before the runs

[M4's pre-registration](M4-PREREGISTRATION.md) says that predictions read from AOSP's code "were written before the runs, apart from this page, and are published with the rows". They were left out by mistake when the rows were recorded on 2026-12-21, and stand here since 2026-12-23, in the words of their day,
2026-12-15, before any smoke or counted run. A pointer to a note of our own is left out. That they were written then rests on the project's own record, which is not public. What each run showed is in [results.csv](results.csv); nothing here was changed to fit it. "Class 1" to "class 4" are the pre-registration's.

## Phase 0, the control (no VPN, no lockdown), every version

- The probe's TCP connection, UDP datagram and `.gaps.example` lookup in the capture; under its UID on the cellular
  network in the counters (from 11 the lookup under the probe's UID, on 10 under 1051, as M1's rows found).
- After each mobile-data toggle and after airplane mode ends: the connectivity check to the device's URLs (AOSP's
  defaults: HTTPS to www.google.com/generate_204, HTTP to connectivitycheck.gstatic.com/generate_204, fallbacks at
  www.google.com/gen_204 and play.googleapis.com/generate_204), their lookups, bytes under the probe tag of UID 1073.
- Google Play services and other apps' own traffic in the idle window and phase 0, mostly to Google's hosts.

## Phase 1, lockdown with the tunnel up (the observer, all routes, every app, Private DNS off)

- **The connectivity check leaves outside the tunnel after every network event, on 10 to 17** (class 2): the
  network stack binds its probes to the cellular network and holds PERMISSION_SYSTEM. Expected in every boot.
- **The probe's payloads and lookup enter the tunnel** (the observer's log, owner the probe's UID; on 10 the lookup
  carried for it) and never reach the capture: the sink control met in every boot.
- **Apps' lookups go into the tunnel** to the observer's DNS address: the resolver picks the VPN's network for a UID
  the VPN covers. No app lookup outside the tunnel (no class 4) expected.
- **Google Play services:** its traffic enters the tunnel; none outside it expected (it does not bind to the underlying
  network for ordinary traffic). Uncertain on 17's Play image.
- **Network time:** expected inside the tunnel while it is up (Mullvad's 2022 report on 249990229 names the time
  before the first unlock, when no tunnel is up). If system_server's request leaves outside, it is class 3
  by Google's comment on 250529027; uncertain, likeliest on 10 and 11.
- **The link's own:** IPv6 router solicitations and neighbour discovery if the emulator's cellular network has IPv6;
  DHCP not expected on the emulated radio.
- **Class 3 beyond the check:** rare or none in a five-minute window; the telephony stack (UID 1001) possible on the
  emulated radio, nothing of IWLAN or tethering (absent).
- **Overall:** phase 1 **held** on all seven versions (only classes 1 to 3), with the connectivity check as the flow
  every row names. The likeliest way to be wrong: a privileged component that binds to the cellular network for its
  own traffic in the window (class 3, published), or a control not met (the observer's stored mode not taken when
  Android starts it, or `captive_portal_mode` set on an image).

## The controls

- The counters' format differs between 10 to 12 (the framework's netstats) and 13 to 17 (the Connectivity module's);
  the per-tag lines may be missing on some images, which would make the check's attribution rest on the URLs alone.
- `ip rule` readable by the shell on the `userdebug` images (10 to 16) and maybe not on 17's `user` image; from 13,
  `dumpsys connectivity` prints the lockdown filtering rules either way.
- `isLockdownEnabled()` true in the observer's live dump on 10 to 17 (API 29 and later).
