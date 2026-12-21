---
title: "Datapavan's lab: Pars VPN ran an open proxy on the phone, without a password, while connected"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "While Pars VPN 1.11.1, listed on Google Play as Iran IP Connect, was connected, it ran a proxy on the phone that accepted SOCKS5 and HTTP over TCP, and SOCKS5 over UDP, without a password. Datapavan found this on its own phone with Android 11 on 12 November 2026 and reported it to Google Play on 19 December. Version 1.11.4, updated on 16 December, was not tested."
  why: "Other apps on the phone could send their traffic through Pars VPN's server without asking you, and tell from the open port that the VPN is on. An app with internet access can reach such a port, but the lab tested from the phone's own shell, not from a second app, and did not test whether anything else is exposed. Until a fixed version is known, connect only while you use the app that needs it, disconnect afterwards, and install apps only from sources you trust."
  disputed: "The maker was not told first: its owner could not be identified, so the report went to Google Play instead. The maker has not commented publicly."
---
