---
title: "一项研究把下载量超过 7 亿次的 VPN 应用归为三个家族"
date: 2025-08-14
categories: ["vpns", "flaws"]
params:
  source: "Mixon-Baca, Knockel and Crandall (FOCI 2025)"
  link: "https://petsymposium.org/foci/2025/foci-2025-0008.php"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/"
  what: "研究人员把在 Google Play 上合计下载量超过 7 亿次的 Android VPN 应用归为三个家族，它们看起来像是彼此独立的公司。其中一些共用硬编码密码，论文称这可能让攻击者解密流量。"
  why: "VPN 应用能看到您的全部流量，而应用商店的页面可能不会显示谁在运营它，也不会显示它对您的保护有多好。"
  disputed: "Help Net Security 后来澄清，并非所有被研究的提供商都故意隐瞒所有权。另外，Snap VPN 的开发者在 2025 年告诉科技透明度项目（Tech Transparency Project），它独立运营，与奇虎 360 没有关联。"
---

## 背景

VPN 应用承载手机的全部网络流量，因此用户必须信任运营它的人。此前 VPN Pro 和随后的科技透明度项目（Tech Transparency Project，TTP）发布的报告，已把几家看似彼此独立的 VPN 提供商，包括 Innovative Connecting、Autumn Breeze 和 Lemon Clove，与同一个所有者以及美国于 2020 年 6 月制裁的中国安全公司奇虎 360 联系起来。研究人员指出，许多此类应用使用的 Shadowsocks 协议是为绕过审查而设计的，而不是为了保持流量私密。

## 事件经过

在 FOCI 2025 研讨会上发表的一篇论文中，亚利桑那州立大学的 Benjamin Mixon-Baca、公民实验室和鲍登学院的 Jeffrey Knockel 以及亚利桑那州立大学的 Jedidiah Crandall 研究了热门的 Android VPN 应用。他们利用企业注册文件、应用代码及其网络流量，把看似不同的提供商归入三个家族，这些家族的应用在 Google Play 上的下载量合计超过 7 亿次。

- **家族 A：** Innovative Connecting、Autumn Breeze 和 Lemon Clove，共八款应用，包括 Turbo VPN、VPN Proxy Master、Snap VPN 和 VPN Monster。这些应用的代码几乎相同，并共用服务器。它们带有一个硬编码的 Shadowsocks 密码，采用薄弱、过时的设置加密。研究人员证明，知道这种密码并能观察应用与其服务器之间流量的人可以将流量解密。即使没有位置权限，这些应用也会查询用户公网 IP 地址的邮政编码并发送到一台 Firebase 服务器，尽管其隐私政策称不收集任何地址。
- **家族 B：** 五家提供商，共八款应用，包括 Global VPN、XY VPN 和 Super Z VPN。它们只支持 Shadowsocks，从 14 个硬编码密码中挑选一个使用，所有服务器都托管在同一家托管公司。其中两款应用的隐私政策明确提到了 Innovative Connecting。
- **家族 C：** X-VPN 和 Fast Potato VPN 背后的两家提供商，它们共用一种自定义隧道协议、同一个预共享密钥和相同的代码保护措施。

这三个家族的应用还都容易受到一种攻击：网络上的人可以据此推断手机在与谁通信。Help Net Security 于 2025 年 8 月 19 日报道了这篇论文。

## 受影响的人群

任何国家中从 Google Play 安装上述 Android 应用的用户。研究人员指出，在使用硬编码密码的情况下，用户的通信遭窃听的风险可能比完全不用 VPN 还高。他们还发现，所分析的应用中有三款与其他 VPN 没有明显关联。

## 个人可以做什么

研究人员建议用户暂时避免使用这些提供商的 Shadowsocks，直到它们修复问题；重视隐私的用户则应更广泛地避免使用 Shadowsocks，包括在这些应用中，因为它并非为隐私而设计。他们还说，使用 Shadowsocks 的 VPN 提供商应向用户坦白其风险。

## 存在争议或尚不清楚之处

2025 年 8 月 29 日，Help Net Security 修改了文章，澄清并非其报道的所有提供商都故意隐瞒所有权，研究人员也没有在所研究的全部应用之间发现隐藏关联。2025 年 6 月，在 Google Play 上被列为 Snap VPN 开发者的 Autumn Breeze 对 TTP 表示，它在新加坡注册，“独立运营”，“与奇虎 360 没有任何关联”。TTP 写道，奇虎 360 曾一度收购 Autumn Breeze，并似乎在 2020 年制裁后不久将其出售，但 Autumn Breeze 的记录中一直列有一名董事，其姓名与曾负责奇虎 360 移动安全部门的一个人相同。论文没有说明这些提供商在论文发表后是否修复了问题。

## 来源

- Benjamin Mixon-Baca、Jeffrey Knockel 和 Jedidiah R. Crandall，[Hidden Links: Analyzing Secret Families of VPN Apps](https://petsymposium.org/foci/2025/foci-2025-0008.php)，Free and Open Communications on the Internet (FOCI) 2025，第 2 期，第 18–27 页。
- Help Net Security，[Android VPN apps used by millions are covertly connected AND insecure](https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/)，2025 年 8 月 19 日，2025 年 8 月 29 日更新。
- Tech Transparency Project，[Spot Check: Apple and Google Still Have a Chinese VPN Problem](https://www.techtransparencyproject.org/articles/spot-check-apple-and-google-still-have-a-chinese-vpn-problem)，2025 年 6 月 12 日。
