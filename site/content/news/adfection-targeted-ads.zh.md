---
title: "欧洲议会在公民实验室发布 AdFection 报告之后，就经由定向广告投放的间谍软件展开辩论"
date: 2026-12-17
categories: ["spyware", "data"]
params:
  head: "经定向广告投放的间谍软件：欧洲议会展开辩论"
  source: "European Parliament"
  link: "https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today"
  source2: "Citizen Lab"
  link2: "https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/"
  what: "公民实验室（Citizen Lab）10 月报告称，以色列广告公司 Discover-Tech 运营一个平台，让间谍软件厂商可以按广告标识符或 IP 地址选定某个人，并在广告显示的那一刻感染其设备，无需任何点按。报告将 2024 年和 2025 年针对半岛电视台至少 45 台设备的攻击，与以这种方式投放的 Candiru 间谍软件联系起来。2026 年 3 月至 6 月，该公司带有攻击脚本的广告在 75,373 个 Android 和 iOS 应用以及 120,768 个网站上展示。欧洲议会于 12 月 17 日就近期有关利用数字广告投放零点击间谍软件的揭露展开辩论。"
  why: "看到这些广告的大多数人并未被选中，也没有收到攻击代码，但广告仍把其设备的数据发回该公司。公民实验室建议重置手机的广告标识符、关闭广告跟踪并屏蔽广告。"
  disputed: "Discover-Tech 和 Candiru 没有回应公民实验室。这些广告还出现在北约、联合国和欧盟机构的网络中，但公民实验室表示，广告在这些网络中展示本身并不能证实存在定向攻击或感染。"
---

## 背景

应用或网站展示广告时，广告通常是在实时竞价中选出的。应用里的广告代码会共享用户和设备的信息，例如广告标识符、位置和 IP 地址，以便买家决定是否出价。公民实验室解释说，这套系统的设计让买家可以通过移动广告 ID、Cookie ID 或 IP 地址锁定某一个人，而且广告可以携带代码，在展示期间于应用或浏览器内运行。

## 事件经过

2026 年 10 月 15 日，多伦多大学公民实验室发布了一份关于 Discover-Tech 的报告。这是一家总部位于以色列、自称广告公司的企业。公民实验室发现，该公司运营一个名为 Controlium 的平台，让客户可以通过广告 ID、浏览器标识符或 IP 地址选定某个人，然后在广告展示时对其设备进行画像或自动感染。公民实验室把这类攻击称为 AdFection，并称这份报告首次公开从技术上证实了通过定向广告投放的零点击间谍软件攻击。

该公司的许多广告都带有一个脚本，在广告展示时联系 Discover-Tech 的服务器并发送用户的广告标识符。服务器决定该设备是否应接收代码。对大多数观看者，它什么也不返回。

2024 年和 2025 年，新闻网络半岛电视台至少有 45 台设备遭到攻击，公民实验室以高置信度认为这些攻击与通过 Discover-Tech 广告投放的 Candiru 间谍软件有关。半岛电视台的网络日志显示，每台受感染设备先联系 Discover-Tech 的服务器，再联系 Candiru 的一台检查服务器，然后联系 Candiru 的一台命令服务器。从一台设备上恢复的间谍软件样本是一个 Windows 文件。Candiru 此后已更名为 Integrity Labs。

公民实验室还分析了 Discover-Tech 一台服务器对所有人公开的近 40 亿条竞价记录。2026 年 3 月至 6 月，带有攻击脚本的广告展示给了 75,373 款 Android 和 iOS 应用的用户以及 120,768 个网站的访问者。公民实验室发现，Discover-Tech 曾被 Google 和行业组织 IAB Europe 列为认可的供应商，两者都在 2026 年 10 月初将其除名；Google 还切断了它接入 Google 广告交易平台的权限。

2026 年 12 月 17 日，欧洲议会与欧盟委员会执行副主席斯特凡·塞茹尔内就“近期披露的将数字广告武器化用于零点击间谍软件的情况”举行了全体会议辩论。EU Perspectives 报道，他表示这些信息如果属实将令人非常担忧，但调查应由各国主管机构负责。

## 受影响的人群

这些广告出现在多种类型的 Android 和 iOS 应用中，包括媒体播放器、一款即时通讯应用、游戏、天气和电子邮件应用，以及许多国家的新闻网站和其他网站。公民实验室称，iOS 应用展示这些广告的次数少于 Android 应用。其数据显示，这些广告曾展示在北约、联合国、欧洲议会、欧盟委员会和欧盟理事会总秘书处的网络上，以及若干国家的政府部门、武装部队和基础设施运营方的网络上。

## 个人可以做什么

公民实验室列出了可以降低部分风险的做法：定期重置手机的广告 ID，关闭广告跟踪并使用应用中的选择退出功能；在浏览器中使用可信的广告拦截扩展，并考虑使用能拦截跟踪的浏览器；考虑在整个网络层面拦截广告，例如在家用路由器上拦截。它建议因身份或工作而面临更高风险的人寻求专家帮助。

## 存在争议或尚不清楚之处

Discover-Tech、Candiru（Integrity Labs）以及报告中点名的其他几家公司没有在给定期限内回应公民实验室的置评请求。公民实验室表示，广告在某个敏感网络上展示，本身并不能证实存在定向攻击或感染，而且它看到的只是该公司一个广告平台在有限时期内的情况。实际有多少人被感染，目前不得而知。

## 来源

- European Parliament，[EP Today](https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today)，2026 年 12 月 17 日。
- Citizen Lab，[Exposing AdFection: How Discover-Tech Turned Targeted Ads Into a Pipeline for Zero-Click Mercenary Spyware](https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/)（第 195 号报告），2026 年 10 月 15 日。
- EU Perspectives，[Spyware adverts put Israel's EU data privileges under fire](https://euperspectives.eu/2026/12/european-lawmakers-demand-action-as-online-ads-becomes-a-weapon-for-spyware/)，2026 年 12 月 18 日。
