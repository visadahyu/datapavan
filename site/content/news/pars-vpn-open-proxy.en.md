---
title: "Datapavan's lab: Pars VPN let any app on the phone use its connection without a password"
date: 2026-12-19
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "While Pars VPN 1.11.1, listed on Google Play as Iran IP Connect, was connected, it ran a proxy on the phone that accepted SOCKS5 and HTTP over TCP, and SOCKS5 over UDP, without a password. Datapavan found this on its own phone with Android 11 on 12 November 2026 and reported it to Google Play on 19 December. Version 1.11.4, listed since 16 December, was not tested."
  why: "Any other app on the phone can send its traffic through Pars VPN's server without asking you, and can tell that the VPN is on; as far as was tested, it cannot read your messages or files through it. Until a fixed version is known, connect only while you use the app that needs it, disconnect afterwards, and install apps only from sources you trust."
  disputed: "The maker was not told first: who publishes the app could not be verified, and whether the proxy is deliberate cannot be ruled out. The maker has not commented publicly."
---
