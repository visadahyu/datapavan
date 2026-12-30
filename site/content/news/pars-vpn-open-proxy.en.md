---
title: "Datapavan's lab: Pars VPN ran an open proxy on the phone, without a password, while connected"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "Pars VPN ran an open proxy without a password on the phone"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "While Pars VPN 1.11.1, listed on Google Play as Iran IP Connect, was connected, it ran a proxy on the phone that accepted SOCKS5 and HTTP over TCP, and SOCKS5 over UDP, without a password. Datapavan found this on its own phone with Android 11 on 12 November 2026 and reported it to Google Play on 19 December. Version 1.11.4, updated on 16 December, was not tested."
  why: "Other apps on the phone could send their traffic through Pars VPN's server without asking you, and tell from the open port that the VPN is on. An app with internet access can reach such a port, but the lab tested from the phone's own shell, not from a second app, and did not test whether anything else is exposed. Until a fixed version is known, connect only while you use the app that needs it, disconnect afterwards, and install apps only from sources you trust."
  disputed: "The maker was not told first: its owner could not be identified, so the report went to Google Play instead. The maker has not commented publicly."
---

## Background

Pars VPN is listed on Google Play as "Iran IP Connect" by the developer "EverythingStudio". Its listing says its main purpose is to give users an Iranian IP address so that they can reach Iranian websites and services, such as banks and government portals, from abroad, and that it is not a traditional VPN service. On 19 December 2026 the listing showed more than 100,000 downloads, ads and in-app purchases. Many VPN apps run a small proxy inside the phone; when such a proxy asks for no password, other apps on the same phone can use it. Local proxy ports without a password in VPN apps have been reported publicly before, for example in v2rayNG's issue tracker in April 2026.

## What happened

On 12 November 2026 Datapavan tested version 1.11.1 of the app, installed from Google Play, on the project's own phone running Android 11, with the app connected in its VPN mode. The tests came from the phone's own shell, over the phone's internal loopback address, not from a second app.

The finding: while Pars VPN is connected, it runs a proxy on the phone, at 127.0.0.1 port 1080, that asks for no password.

- It accepted SOCKS5 connections without a password, even from a client that offered one.
- The same port worked as an HTTP proxy: a request for a test page went through the VPN's server, and the page came back.
- It also relayed UDP without a password: a DNS query to a public resolver went through the VPN's server, and the answer came back.
- When another app took over the phone's VPN, Android stopped Pars VPN's VPN and the port closed.

Nothing in the app's menu turns this proxy on or off; it is there whenever the VPN is connected.

Under the project's rule for apps whose owner cannot be identified (ADR 0064, decision 4), the maker was not told first. The app's signing certificate names no one, and the developer details on the store listing could not be tied to the signer. The project reported the app to Google Play on 19 December 2026 through its policy violation form, under Device and Network Abuse, without reproduction details, and published the finding the same day. No reproduction steps are published.

## Who is affected

Users of Pars VPN version 1.11.1 on Android, while the VPN is connected. The listing showed version 1.11.4, updated on 16 December 2026, which was not tested.

## What a person can do

The project's findings page suggests: connect Pars VPN only while using the app that needs it, and disconnect afterwards, since the port closes when the VPN is off; install apps only from sources you trust, since other apps on the phone could use the proxy while Pars VPN is on; and, if the app disappears from Google Play, do not install copies from unknown websites or channels, since an installed copy keeps working but gets no updates. For personal help, the Digital First Aid Kit lists free helplines, among them Access Now's Digital Security Helpline. No fixed version is known.

## What is disputed or not known

The lab reached the port from the phone's shell. An ordinary app with internet access can reach the same loopback port, which is how Android works, but a test from a second app was not made. Not checked: other versions, including 1.11.4; whether apps excluded from the VPN can reach the port; whether other devices on the same Wi-Fi can; a full SOCKS5 connection over TCP (that check stopped at the greeting); and whether an app can learn the VPN server's address through the port. The tests showed that the port carries traffic through the VPN's server; whether it exposes anything else was not tested. The maker has not commented publicly. The finding rests on one phone, one version and one day.

## Sources

- Datapavan, [Pars VPN ("Iran IP Connect") 1.11.1: an open proxy on the phone while it is connected](https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md), 19 December 2026.
- Google Play, [Iran IP Connect's listing](https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn), read 21 December 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 December 2026.
- v2rayNG, [issue #5467](https://github.com/2dust/v2rayNG/issues/5467), April 2026.
