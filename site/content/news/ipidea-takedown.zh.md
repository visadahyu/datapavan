---
title: "Google 打击 IPIDEA，一个建立在普通应用之上的代理网络"
date: 2026-01-29
categories: ["malware", "data"]
params:
  source: "Google Threat Intelligence Group"
  link: "https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network"
  source2: "iTnews"
  link2: "https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262"
  what: "Google 对 IPIDEA 采取了法律行动，并查明了超过 600 款代码与其相连的 Android 应用，这些应用通常通过按下载量向开发者付费的 SDK 与其相连。这些应用用户的手机可能会传输陌生人的流量。Google 称，经过认证的设备上的 Play Protect 现在会就已知使用这些 SDK 的应用发出警告并将其移除。"
  why: "您为其他用途选择的应用可能把您的连接借给别人，而这些流量会与您的地址关联。"
  disputed: "IPIDEA 否认曾运营或控制僵尸网络，并称 Google 事先没有联系它。它承认开放网络可能被滥用，也承认一些转售商没有完全执行其客户审查。"
---

## 背景

住宅代理网络出售普通家庭网络连接的使用权：客户的流量经由某人的手机、电脑或电视盒子发出，看起来就像来自那户人家的地址。Google 威胁情报小组（GTIG）解释说，这类网络需要在数以百万计的消费设备上运行代码。这些代码通过三种途径到达设备：预装在设备上，通过带有隐藏代理代码的应用，或通过为人们的“闲置带宽”付费的应用。

## 事件经过

2026 年 1 月 29 日，GTIG 表示，Google 及其合作伙伴当周对 IPIDEA 采取了行动，GTIG 认为它是全球最大的住宅代理网络之一。Google 采取法律行动，关停用于控制设备并经由设备转发流量的域名，以及用于推销 IPIDEA 产品的域名；与平台、执法机构和研究人员分享了 IPIDEA 软件工具包的技术细节；并让 Google Play Protect 就已知含有这些工具包的应用向用户发出警告、将其移除，并阻止新的安装。GTIG 认为，这使运营者可用的设备池减少了数百万台。

GTIG 表示，同一批人控制着一系列看似独立的代理和 VPN 品牌，以及几个开发者可以有偿嵌入自己应用的软件开发工具包（SDK），通常按下载量付费：Castar SDK、Earn SDK、Hex SDK 和 Packet SDK。一旦应用中含有这样的工具包，设备就会成为该网络的出口节点，而应用照常执行其正常功能。GTIG 在多个下载来源中发现了 600 多款含有连接该网络控制服务器代码的 Android 应用；其中大多数是普通的工具、游戏和内容类应用。同一批运营者的一些免费 VPN 应用，例如 Galleon VPN 和 Radish VPN，也在没有明确告知的情况下把设备接入了该网络。GTIG 还发现了 3,075 个与该网络联系的 Windows 文件。

GTIG 表示，IPIDEA 的工具包帮助把设备加入了 BadBox 2.0、Aisuru 和 Kimwolf 等僵尸网络，而且在 2026 年 1 月的一周内，它就看到 550 多个威胁团体利用 IPIDEA 的出口节点隐藏其活动。

## 受影响的人群

在 Android 及其他系统上装有含这些工具包的应用的人，以及装有隐藏代理软件的电视盒子等未认证设备的用户。GTIG 表示，这些用户把自己的地址借给了他人的活动，可能因此被标记或封锁，而且不受他们控制的流量会经过他们的设备；其分析发现，IPIDEA 的代理还会向设备本身发送流量，这可能使同一家庭网络中的其他设备暴露在风险之下。

## 个人可以做什么

GTIG 建议对为“未使用带宽”或“分享您的网络”付费的应用保持高度警惕；使用官方应用商店；检查第三方 VPN 和代理应用的权限；保持 Google Play Protect 开启；并从信誉良好的厂商购买电视盒子等联网设备，同时检查设备是否获得 Play Protect 认证。

## 存在争议或尚不清楚之处

据 iTnews 报道隶属于 Jiangsu Aidi Information Technology 的 IPIDEA 在其网站上发表声明作出回应。它表示自己从未运营或控制过僵尸网络，今后也不会；否认自己是 BadBox 2.0 的运营者或技术提供方；并表示 GTIG 在发布前没有联系它。它表示，使用其 SDK 的应用必须在首次启动时告知用户其设备可能充当出口节点，它也会核实客户身份，但承认部分经销商没有严格执行这些核查。它承认任何开放的网络都可能被滥用。GTIG 指出，代理网络之间的重叠使精确统计和归因变得困难。iTnews 于 2026 年 2 月 4 日报道，IPIDEA 的公司网站已无法访问。

## 来源

- Google Threat Intelligence Group，[No Place Like Home Network: Disrupting the World's Largest Residential Proxy Network](https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network)，2026 年 1 月 29 日。
- iTnews，[Global proxy operator IPIDEA denies Google's malicious intent allegations](https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262)，2026 年 1 月 30 日，2026 年 2 月 4 日更新。
