---
title: "Datapavan 实验室：Pars VPN 连接期间在手机上运行一个无需密码的开放代理"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "Pars VPN 在手机上运行无需密码的开放代理"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Pars VPN 1.11.1（在 Google Play 上名为 Iran IP Connect）连接期间，会在手机上运行一个代理，无需密码即可接受基于 TCP 的 SOCKS5 和 HTTP，以及基于 UDP 的 SOCKS5。Datapavan 于 2026 年 11 月 12 日在自己的 Android 11 手机上发现这一点，并于 12 月 19 日向 Google Play 报告。12 月 16 日更新的 1.11.4 版未经测试。"
  why: "手机上的其他应用可能不经您同意，就通过 Pars VPN 的服务器发送自己的流量，并从开放的端口得知 VPN 已开启。有联网权限的应用能够访问这样的端口，但实验室是从手机自身的 shell 测试的，并未使用第二个应用，也没有测试是否还会借此暴露其他内容。在已知有修复版本之前，请只在使用需要它的应用时连接，用完即断开，并且只从您信任的来源安装应用。"
  disputed: "没有事先通知开发者：无法确认这款应用的所有者，因此报告改为提交给 Google Play。开发者没有公开回应。"
---

## 背景

Pars VPN 在 Google Play 上以“Iran IP Connect”为名上架，开发者为“EverythingStudio”。其应用页面称，它的主要用途是给用户一个伊朗 IP 地址，让他们能从国外访问伊朗的网站和服务，例如银行和政府门户网站，并称它不是传统的 VPN 服务。2026 年 12 月 19 日，该页面显示下载量超过 100,000 次，并含有广告和应用内购买。许多 VPN 应用会在手机内运行一个小型代理；当这种代理不要求密码时，同一部手机上的其他应用就可以使用它。VPN 应用中无需密码的本地代理端口此前已有公开报告，例如 2026 年 4 月在 v2rayNG 的问题跟踪系统中。

## 事件经过

2026 年 11 月 12 日，Datapavan 在本项目自己的一部 Android 11 手机上测试了从 Google Play 安装的该应用 1.11.1 版，测试时应用处于 VPN 模式并已连接。测试是从手机自身的命令行外壳、通过手机内部的环回地址进行的，而不是从另一个应用发起的。

发现：只要 Pars VPN 处于连接状态，它就会在手机上运行一个不要求密码的代理，地址为 127.0.0.1，端口 1080。

- 它接受无需密码的 SOCKS5 连接，即使客户端提供了密码也一样。
- 同一个端口也能作为 HTTP 代理使用：对一个测试页面的请求经由 VPN 的服务器发出，页面也返回了。
- 它还能在无需密码的情况下中继 UDP：一个发往公共解析器的 DNS 查询经由 VPN 的服务器发出，应答也返回了。
- 当另一个应用接管手机的 VPN 时，Android 停止了 Pars VPN 的 VPN，端口随之关闭。

应用菜单里没有任何开启或关闭这个代理的选项；只要 VPN 处于连接状态，它就存在。

根据本项目针对无法确定所有者的应用的规则（ADR 0064，第 4 项决定），没有事先通知开发者。该应用的签名证书没有写明任何人的名字，商店页面上的开发者信息也无法与签名者对应起来。2026 年 12 月 19 日，本项目通过 Google Play 的违反政策举报表，在 Device and Network Abuse 类别下向 Google Play 举报了该应用，没有附上复现细节，并于同一天公布了这一发现。复现步骤不予公布。

## 受影响的人群

在 Android 上使用 Pars VPN 1.11.1 版、且 VPN 处于连接状态的用户。商店页面显示的是 2026 年 12 月 16 日更新的 1.11.4 版，该版本未经测试。

## 个人可以做什么

本项目的发现页面建议：只在使用需要它的应用时才连接 Pars VPN，用完后断开，因为 VPN 关闭时端口也会关闭；只从您信任的来源安装应用，因为在 Pars VPN 开启期间，手机上的其他应用可能会使用这个代理；如果该应用从 Google Play 消失，不要从不明网站或渠道安装其副本，因为已安装的副本仍能运行，但不会再收到更新。如需个人帮助，Digital First Aid Kit 列有免费求助热线，其中包括 Access Now 的 Digital Security Helpline。目前没有已知的修复版本。

## 存在争议或尚不清楚之处

实验室是从手机的命令行外壳访问到该端口的。具有网络访问权限的普通应用也能访问同一个环回端口，这是 Android 的工作方式，但没有从另一个应用进行测试。未经核查的方面：其他版本，包括 1.11.4；被排除在 VPN 之外的应用能否访问该端口；同一 WLAN 中的其他设备能否访问；通过 TCP 建立完整的 SOCKS5 连接（该检查在问候阶段就停止了）；以及应用能否通过该端口得知 VPN 服务器的地址。测试表明，该端口会把流量经由 VPN 的服务器传出；它是否还暴露了其他东西，没有测试。开发者没有公开发表评论。这一发现基于一部手机、一个版本和一天的测试。

## 来源

- Datapavan，[Pars VPN ("Iran IP Connect") 1.11.1: an open proxy on the phone while it is connected](https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md)，2026 年 12 月 19 日。
- Google Play，[Iran IP Connect 的应用页面](https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn)，2026 年 12 月 21 日查阅。
- Datapavan，[ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md)，2026 年 12 月 19 日。
- v2rayNG，[issue #5467](https://github.com/2dust/v2rayNG/issues/5467)，2026 年 4 月。
