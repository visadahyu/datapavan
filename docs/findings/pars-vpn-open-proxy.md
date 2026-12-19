# Pars VPN ("Iran IP Connect") 1.11.1: other apps on the phone can use its connection

- **Published:** 2026-12-19, under [ADR 0064](../decisions/0064-findings-in-other-makers-apps.md), decision 4. The
  maker was not told first: who publishes the app could not be verified, and that the flaw is deliberate cannot be
  ruled out (see "The maker's answer"). It was reported to Google Play the same day.
- **App:** Pars VPN, listed on Google Play as "Iran IP Connect" by the developer "EverythingStudio"
  ([its listing](https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn)); package
  `com.everythingStudio.parsVpn`, version 1.11.1. Its code sits under another package name,
  `com.neomanera.ipconnect`, and every name field of its signing certificate reads "Unknown"; the certificate's SHA-256
  begins `e5ae6d6b` and ends `6211d1`. The APK's own file hash was not recorded. On 2026-12-19 the listing showed
  more than 100,000 downloads, ads and in-app purchases.
- **Where it came from:** installed from Google Play on 2026-11-12.
- **Method:** a lab test on the project's own phone, running Android 11, on 2026-11-12, about 16:30 to 16:45 UTC,
  with Pars VPN connected in its VPN mode. The probes came from a shell on the phone, over its loopback address
  (127.0.0.1), which any app with the ordinary internet permission can reach.
- **Later versions:** the listing showed version 1.11.4, updated on 16 December 2026. It was not tested.

## What was found

While Pars VPN is connected, it runs a proxy on the phone, at 127.0.0.1 port 1080, that asks for no password:

1. **SOCKS5 over TCP.** A SOCKS5 greeting was accepted with "no authentication required", also when the greeting
   offered a user name and password.
2. **HTTP.** The same port works as an HTTP proxy. A request for a test page through it was carried through the VPN's
   server, and the page came back.
3. **SOCKS5 over UDP.** The port also takes SOCKS5 UDP datagrams, without the request that SOCKS5 normally requires
   first and without a password. One datagram carried a DNS query to a public resolver through the VPN's server, and
   the answer came back.
4. **When another app takes the VPN,** Android stops Pars VPN's VPN, its core stops, and the port closes.

Nothing in the app's menu turns this proxy on or off; it is there whenever the VPN is connected.

The class of flaw is known: local SOCKS5 ports without a password in VPN apps were reported publicly before, for
example in [v2rayNG issue #5467](https://github.com/2dust/v2rayNG/issues/5467) of April 2026. Pars VPN is not named in
any public source the project found.

## What it means for its users

- **Another app on the phone can send its traffic through Pars VPN's server without asking the user.** It goes out
  from the VPN's address, in the user's session.
- **Another app can tell that Pars VPN is on,** and learn the address it uses, by connecting through the port. Some
  apps report VPN use; this makes it trivial.
- **What it does not do,** as far as was tested: it does not let other apps read the user's messages, passwords or
  files, or see what the user does in other apps. It lets them use the same connection and notice the VPN.

## What users can do now

- No fixed version is known. Version 1.11.4 was not tested; if a later version is checked, this page will say so.
- Connect Pars VPN only while you use the app that needs it, and disconnect afterwards. The port closes when the VPN
  is off.
- Install apps only from sources you trust, since any app on the phone can use the proxy while Pars VPN is on.
- If Pars VPN disappears from Google Play, an installed copy keeps working but gets no updates. Do not install copies
  from unknown websites or channels.
- For personal help, the [Digital First Aid Kit](https://digitalfirstaid.org) lists free helplines, among them Access
  Now's Digital Security Helpline.

## The maker's answer

The maker was not told, as ADR 0064, decision 4 says for an app whose owner cannot be verified and whose flaw may be
deliberate:
- the signing certificate carries no name, and the code's package name matches neither the app's nor the developer's;
- the developer's name rests on the store listing alone;
- whether the open proxy is deliberate cannot be ruled out.

The flaw was reported to Google Play on 2026-12-19 through its policy form, without reproduction details. The maker
has not commented publicly. An answer, if one comes, will be quoted here.

## What was not checked

- Versions other than 1.11.1, including 1.11.4.
- Whether apps left out of the VPN in Pars VPN's own list of apps can reach the port.
- Whether other devices on the same Wi-Fi can reach the port, and whether it also listens on the IPv6 loopback
  address.
- A full SOCKS5 connection through the port (the HTTP and UDP checks went through the server; the TCP check stopped at
  the greeting).
- A test from an ordinary app rather than the phone's shell.

The evidence is the project's private lab record of 2026-11-12. The finding rests on one phone, one version and one
day. No reproduction steps are published.
