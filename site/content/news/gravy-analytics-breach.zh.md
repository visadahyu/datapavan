---
title: "Gravy Analytics 遭黑客入侵，显示了应用中的位置数据如何流向经纪商"
date: 2025-01-07
categories: ["data"]
params:
  source: "404 Media"
  link: "https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/"
  source2: "The Register"
  link2: "https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/"
  what: "黑客声称从经纪商 Gravy Analytics 窃取了客户名单和智能手机位置数据，该公司后来证实发生了入侵事件。一起诉讼称，这些坐标是通过 Tinder、Grindr 和 Candy Crush 等应用得来的。"
  why: "日常应用中的位置数据可能落入用户从未听说过的公司手中，继而落入黑客手中。"
  disputed: "Gravy 称它自己不跟踪用户，数据是从经纪商和聚合商处获得授权的。17 TB 的规模是黑客的说法，应用名单则来自一起诉讼。"
---

## 背景

Gravy Analytics 是一家美国位置数据经纪商；据 404 Media 报道，其子公司 Venntel 曾向美国政府出售智能手机位置数据。2023 年，它与在挪威创立的公司 Unacast 合并。TechCrunch 报道，Gravy 声称每天追踪超过十亿台设备，其大部分数据来自实时竞价，即在瞬间决定手机展示哪条广告的拍卖；在这类拍卖中，竞价方可以看到设备的详情、其 IP 地址，有时还有精确位置。

## 事件经过

2025 年 1 月 7 日，404 Media 报道，黑客声称入侵了 Gravy Analytics，窃取了客户名单、整个行业的信息以及能显示人们精确行踪的智能手机位置数据，并威胁要将其公开。The Register 报道，一名犯罪分子在俄语网络犯罪论坛 XSS 上发布了截图，声称从该公司的亚马逊云存储中盗取了 17 TB 的记录。

Gravy Analytics 在由其律师提交给挪威数据保护机构的通知中表示，它于 2025 年 1 月 4 日发现其亚马逊云环境遭到未经授权的访问，看来是通过一个被盗用的访问密钥，而且它是从入侵者本人那里得知此事的。它表示，入侵者获取了一些文件，这些文件的内容以及是否包含个人数据仍在调查中；任何个人数据很可能与向 Gravy 提供数据的第三方服务的用户有关；它已更换访问密钥，并短暂下线了其数据处理平台。它还通知了英国信息专员办公室。

TechCrunch 报道，据获得样本的 Predicta Lab 的 Baptiste Robert 称，黑客公布了一份包含超过 3000 万个位置点的样本。样本中包括位于白宫、克里姆林宫、梵蒂冈城和军事基地的设备，还能追踪一个普通人从纽约到其田纳西州的家。The Register 于 2025 年 2 月 6 日报道，北加州的一起新诉讼（自 1 月以来针对 Gravy 的至少第四起诉讼）称，被盗数据包含美国、俄罗斯和欧洲数千万个手机坐标，这些数据是通过 Tinder、Grindr、Candy Crush、Subway Surfers、Moovit、MyFitnessPal 以及许多 VPN 应用等获得的。

## 受影响的人群

手机应用在广告系统中展示过广告或共享过位置的人，涉及 Android 和 iPhone，遍及许多国家。TechCrunch 指出，样本中提到的一些应用，包括 FlightRadar、Grindr 和 Tinder，否认与 Gravy 有任何直接业务关系，但承认会展示广告；由于广告系统的运作方式，一个应用的用户数据可能在该应用不知情、未同意的情况下被收集。

## 个人可以做什么

TechCrunch 援引电子前哨基金会（Electronic Frontier Foundation）的建议，推荐在手机上使用广告拦截器或内容拦截器。在 Android 上，它建议进入手机设置中的“隐私”再到“广告”，如果有删除广告 ID 的选项就将其删除，否则定期重置；在 iPhone 上，关闭应用的跟踪请求。它还说，不在应用不需要时授予其精确位置，可以减少现存的数据量。

## 存在争议或尚不清楚之处

Gravy 表示，它不追踪手机用户，也不直接从个人或应用收集位置数据，而是获得授权使用经纪商和聚合商大规模购买的商业数据。17 TB 的规模是黑客的说法；该公司自己的通知没有证实文件的内容。应用名单来自一起诉讼的指控，而非法院的认定。404 Media 发现，大部分位置数据是根据 IP 地址推断的，而不是取自手机的 GPS。Gravy-Unacast 没有回复 The Register。

## 来源

- 404 Media，[Hackers Claim Massive Breach of Location Data Giant, Threaten to Leak Data](https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/)，2025 年 1 月 7 日（仅开头部分可免费阅读）。
- The Register，[Coordinates of millions of smartphones feared stolen, sparking yet another lawsuit against data broker](https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/)，2025 年 2 月 6 日。
- Gravy Analytics / Unacast，[Notification of a personal data breach to the Norwegian Data Protection Authority](https://s3.documentcloud.org/documents/25485205/datatilsynet-unacast-security-incident-notification-redacted.pdf)（DocumentCloud 上经涂黑处理的副本），2025 年 1 月。
- TechCrunch，[A breach of Gravy Analytics' huge trove of location data threatens the privacy of millions](https://techcrunch.com/2025/01/13/gravy-analytics-data-broker-breach-trove-of-location-data-threatens-privacy-millions/)，2025 年 1 月 13 日。
