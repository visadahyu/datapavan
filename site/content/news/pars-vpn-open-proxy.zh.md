---
title: "Datapavan 实验室：Pars VPN 让手机上的任何应用无需密码即可使用它的连接"
date: 2026-12-19
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Pars VPN 1.11.1（在 Google Play 上名为 Iran IP Connect）连接期间，会在手机上运行一个代理，无需密码即可接受基于 TCP 的 SOCKS5 和 HTTP，以及基于 UDP 的 SOCKS5。Datapavan 于 2026 年 11 月 12 日在自己的 Android 11 手机上发现这一点，并于 12 月 19 日向 Google Play 报告。自 12 月 16 日起上架的 1.11.4 版未经测试。"
  why: "手机上的任何其他应用都可以不经您同意，通过 Pars VPN 的服务器发送自己的流量，并得知 VPN 已开启；就测试所及，它们无法借此读取您的消息或文件。在已知有修复版本之前，请只在使用需要它的应用时连接，用完即断开，并且只从您信任的来源安装应用。"
  disputed: "没有事先通知开发者：无法核实是谁发布了这款应用，也不能排除这个代理是有意为之。开发者没有公开回应。"
---
