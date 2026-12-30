---
title: "免费 Android VPN 应用：281 款中有 29 款泄漏用户流量"
date: 2026-12-28
categories: ["vpns", "data"]
params:
  source: "40C3 演讲（media.ccc.de）"
  link: "https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps"
  source2: "Wang et al. (NDSS 2026)"
  link2: "https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf"
  what: "三所大学的研究人员发现，在 Google Play 的 281 款热门免费 VPN 应用中，有 29 款泄漏了本应受到保护的流量。其中四款使用的隧道完全没有加密。五款应用以未加密的方式获取 VPN 设置，同一网络上的人可以借此把连接引到自己的服务器。这项研究于 2026 年 2 月发表，并于 12 月 28 日在 40C3 大会上再次介绍。这些应用选自 Google Play 2024 年 11 月的搜索结果，并在论文发表前接受测试，因此此后可能已有变化。"
  why: "VPN 应用处理手机的全部网络流量。使用它的人，是把信任从互联网服务提供商转移到了应用的开发者身上。The Hacker News 指出，这些缺陷中最严重的在应用里是看不出来的。徽章也不能说明一切：演讲的介绍说，被研究的应用中有十一款获得过 Google Play 的独立安全审查徽章。"
  disputed: "Google 于 7 月告诉 The Hacker News，如果发现应用违反其规则，它会采取行动。它没有说明是否会审查该报道中点名的应用。研究人员的一次新测试显示，到那时，五款设置未加密的应用中有两款已不再这样传输。这些应用如今的表现如何，尚不清楚。"
---

## 背景

VPN 通过加密隧道把手机的流量发送到提供商的服务器，这样互联网服务提供商或 Wi-Fi 网络的所有者就无法读取。取代它们位置的，是 VPN 提供商。

密歇根大学、新墨西哥大学和 IIT Delhi 的研究人员开发了一个名为 MVPNalyzer 的系统，用来检查 Android VPN 应用在这方面做得如何。他们在运行 Android 14 的手机上测试了无需账户也无需付费即可使用的应用。

## 事件经过

**泄漏。** 24 款应用让 DNS 查询流出隧道，这些查询会显示某人访问了哪些网站。六款让浏览器的流量流出，四款的隧道没有加密。有些应用同时属于其中几类；合计为 29 款。

**未加密的数据。** 61 款应用在隧道之外以未加密的方式发送了部分数据。其中五款发送的数据包括存有 VPN 设置的文件。同一网络上的人可以替换这个文件，把手机引到自己的服务器。研究人员在自己的手机上证实了这种做法可行。

**容易识别。** 143 款应用可以用简单的手段识别为 VPN，例如根据它们使用的端口。其中约三分之二明示或暗示自己能绕过封锁。

**跟踪。** 76 款应用发送了手机的广告标识符。246 款应用，即超过 80%，联系了列在广告和跟踪服务名单上的地址。

**那五款应用。** The Hacker News 于 7 月公布了它们的名称和软件包名，因为其中几款与别的应用同名。在研究人员当时的新测试中：

- VPN Pro（com.nebulatech.voocvpnpro）和 Hexa VPN（com.secure.vpn.proxy）已不再以未加密的方式传输该文件。
- BambooVPN: Turbo Fast VPN（free.vpn.unblock.proxy.bamboovpn）、Free VPN（com.appoxide.freevpn）和 101 VPN（com.shwe.vpn101）仍然如此。

BambooVPN 和 VPN Pro 答复了研究人员，并承诺改用 HTTPS。另外三款没有答复。以上都是 2026 年 7 月的情况，不代表今天。

## 受影响的人群

使用研究发现有问题的应用的人。按论文的统计，这些应用的安装量超过 22 亿次；其中 24 款有 DNS 泄漏的应用占 3.6 亿次。这项研究只涉及免费的 Android 应用，对 iPhone 应用没有任何说明。

## 个人可以做什么

- 在[论文](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf)最后一页的表格中查找该应用。表格按问题类型列出应用，遇到同名的应用会注明软件包名。它显示的是当时的发现，而不是应用今天的状况。上述五款应用中有四款，在表中找不到 The Hacker News 所给的名称，因此表中没有某个名称，并不表示该应用没有问题。
- The Hacker News 建议，优先选择近期公布过独立安全审计的提供商，并对充满广告的免费应用保持警惕。
- 把“Verified”徽章或不保留日志的承诺当作起点，而不是证明。

## 存在争议或尚不清楚之处

有些数字并不一致。The Hacker News 写的是 169 款容易识别的应用和 24 亿次安装；论文中是 143 款和 22 亿次，本文以论文为准。

Google 告诉 The Hacker News，该徽章表示应用通过了 App Defense Alliance 的一家实验室的安全评估。演讲的介绍没有说明是哪十一款应用拥有徽章，也没有说明在它们身上发现了哪些问题。

论文说，研究人员把可被利用的缺陷告知了提供商，但没有告知跟踪以及应用有多容易被识别的问题。7 月的新测试之后有何变化，尚不清楚。

## 来源

- Aaron Ortwein，[Can You Trust Your VPN? An Audit of 281 Android VPN Apps](https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps)，40C3 演讲，2026 年 12 月 28 日。
- Wayne Wang、Aaron Ortwein、Enrique Sobrados 等，[MVPNalyzer: An Investigative Framework for Auditing the Security & Privacy of Mobile VPNs](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf)，NDSS Symposium，2026 年 2 月。
- The Hacker News，[Study of 281 Free Android VPN Apps Finds Traffic Leaks, Unencrypted Data, and Tracking](https://thehackernews.com/2026/07/study-of-281-free-android-vpn-apps.html)，2026 年 7 月 10 日，2026 年 7 月 12 日更新。
