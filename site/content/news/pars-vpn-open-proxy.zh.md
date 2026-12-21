---
title: "Datapavan 实验室：Pars VPN 连接期间在手机上运行一个无需密码的开放代理"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Pars VPN 1.11.1（在 Google Play 上名为 Iran IP Connect）连接期间，会在手机上运行一个代理，无需密码即可接受基于 TCP 的 SOCKS5 和 HTTP，以及基于 UDP 的 SOCKS5。Datapavan 于 2026 年 11 月 12 日在自己的 Android 11 手机上发现这一点，并于 12 月 19 日向 Google Play 报告。12 月 16 日更新的 1.11.4 版未经测试。"
  why: "手机上的其他应用可能不经您同意，就通过 Pars VPN 的服务器发送自己的流量，并从开放的端口得知 VPN 已开启。有联网权限的应用能够访问这样的端口，但实验室是从手机自身的 shell 测试的，并未使用第二个应用，也没有测试是否还会借此暴露其他内容。在已知有修复版本之前，请只在使用需要它的应用时连接，用完即断开，并且只从您信任的来源安装应用。"
  disputed: "没有事先通知开发者：无法确认这款应用的所有者，因此报告改为提交给 Google Play。开发者没有公开回应。"
---
