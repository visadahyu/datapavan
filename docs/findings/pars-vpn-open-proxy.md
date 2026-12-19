# Pars VPN ("Iran IP Connect") 1.11.1: an open proxy on the phone while it is connected

- **Published:** 2026-12-19, under [ADR 0064](../decisions/0064-findings-in-other-makers-apps.md), decision 4. The
  maker was not told first: its owner could not be identified (see "The maker's answer"), so the report went to
  Google Play, the same day.
- **App:** Pars VPN, listed on Google Play as "Iran IP Connect" by the developer "EverythingStudio"
  ([its listing](https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn)); package
  `com.everythingStudio.parsVpn`, version 1.11.1. Its code sits under another package name,
  `com.neomanera.ipconnect`, and every name field of its signing certificate reads "Unknown"; the certificate's SHA-256
  begins `e5ae6d6b` and ends `6211d1`. The APK's own file hash was not recorded. On 2026-12-19 the listing showed
  more than 100,000 downloads, ads and in-app purchases.
- **Where it came from:** installed from Google Play on 2026-11-12.
- **Method:** a lab test on the project's own phone, running Android 11, on 2026-11-12, about 16:30 to 16:45 UTC,
  with Pars VPN connected in its VPN mode. The probes came from the phone's own shell (through adb), over its
  loopback address (127.0.0.1), not from a second app. An app with only the ordinary internet permission can reach
  the same loopback port, which is how Android works, but no second app was used.
- **Later versions:** the listing showed version 1.11.4, updated on 16 December 2026. It was not tested.

## What was found

While Pars VPN is connected, it runs a proxy on the phone, at 127.0.0.1 port 1080, that asks for no password:

1. **SOCKS5 over TCP.** It accepted SOCKS5 without a password, also from a client that offered one.
2. **HTTP.** The same port works as an HTTP proxy. A request for a test page through it was carried through the VPN's
   server, and the page came back.
3. **SOCKS5 over UDP.** The port also relays UDP, without a password. One datagram carried a DNS query to a public
   resolver through the VPN's server, and the answer came back.
4. **When another app takes the VPN,** Android stops Pars VPN's VPN, its core stops, and the port closes.

Nothing in the app's menu turns this proxy on or off; it is there whenever the VPN is connected.

The class of flaw is known: local SOCKS5 ports without a password in VPN apps were reported publicly before, for
example in [v2rayNG issue #5467](https://github.com/2dust/v2rayNG/issues/5467) of April 2026, and a public scanner
looks for such ports, port 1080 among them. Pars VPN is not named in any public source the project found.

## What it means for its users

- **Other apps on the phone could send their traffic through Pars VPN's server without asking the user.** The lab
  did this from the phone's shell. An ordinary app can reach the same loopback port, but a test from a second app
  was not made. Such traffic goes out from the VPN server's address, as the user's own traffic does.
- **An app could also tell from the open port that Pars VPN is on.** Some apps report VPN use; an open port makes
  that easy. Whether an app can learn the VPN server's address through the port was not tested.
- **What the tests showed** is that the port carries traffic through the VPN's server. Whether it exposes anything
  else was not tested.

## What users can do now

- No fixed version is known. Version 1.11.4 was not tested; if a later version is checked, this page will say so.
- Connect Pars VPN only while you use the app that needs it, and disconnect afterwards. The port closes when the VPN
  is off.
- Install apps only from sources you trust, since other apps on the phone could use the proxy while Pars VPN is on.
- If Pars VPN disappears from Google Play, an installed copy keeps working but gets no updates. Do not install copies
  from unknown websites or channels.
- For personal help, the [Digital First Aid Kit](https://digitalfirstaid.org) lists free helplines, among them Access
  Now's Digital Security Helpline.

## The maker's answer

The maker was not told, under ADR 0064, decision 4: the app's owner could not be identified. Its signing certificate
names no one, and the developer details on the store listing could not be tied to the signer. So the report went to
Google Play, not to the maker.

It was reported on 2026-12-19 through Google Play's policy violation form, which now takes only fields to choose
from: the package, and the policy it falls under (Device and Network Abuse). No description and no reproduction
details were sent. The maker has not commented publicly. An answer, if one comes, will be quoted here.

## What was not checked

- Versions other than 1.11.1, including 1.11.4.
- Whether apps left out of the VPN in Pars VPN's own list of apps can reach the port.
- Whether other devices on the same Wi-Fi can reach the port, and whether it also listens on the IPv6 loopback
  address.
- A full SOCKS5 connection through the port (the HTTP and UDP checks went through the server; the TCP check stopped at
  the greeting).
- A test from an ordinary app rather than the phone's shell.
- Whether an app can learn the VPN server's address through the port.

The evidence is the project's private lab record of 2026-11-12. The finding rests on one phone, one version and one
day. No reproduction steps are published.
