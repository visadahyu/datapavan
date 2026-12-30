---
title: "FBI 就 BADBOX 2.0 发出警告：数百万台家用设备被感染，部分在购买前就已感染"
date: 2025-06-05
categories: ["malware"]
params:
  head: "BADBOX 2.0：FBI 警告数百万台家用设备被感染"
  source: "FBI Internet Crime Complaint Center"
  link: "https://www.ic3.gov/PSA/2025/PSA250605"
  source2: "Google"
  link2: "https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/"
  what: "FBI 称，电视盒子、投影仪等数百万台设备，通过出售前就已配置的软件或设置时必须安装的应用，加入了 BADBOX 2.0 僵尸网络。Google 称该僵尸网络感染了超过 1000 万台未经认证的 Android 设备，并已起诉其运营者。"
  why: "这类软件可能在您拆开设备之前就已存在，被感染的设备最终会进入犯罪分子使用的代理服务。"
  disputed: "Google 关于运营者的说法是其诉讼中的指控。"
---

## 背景

BADBOX 于 2023 年首次被公开披露：出售时就已带有后门恶意软件的 Android 设备。HUMAN Security 的 Satori 研究人员与合作伙伴对其进行了打击，德国政府还于 2024 年 12 月关停了其部分基础设施。2025 年 3 月 5 日，HUMAN 报告了它的后继者 BADBOX 2.0，称其为迄今发现的最大的受感染联网电视设备僵尸网络。

## 事件经过

HUMAN 发现，BADBOX 2.0 始于低价消费设备上的一个后门，让运营者能够远程加载欺诈模块。这个后门通过三种方式进入设备：预装在设备上、设备首次启动时从命令服务器获取，或由用户从第三方应用市场下载。运营者利用这些设备进行广告欺诈（通过隐藏广告和隐藏浏览器窗口）、点击欺诈，并把设备当作住宅代理，在未经机主许可的情况下出售设备 IP 地址的使用权。HUMAN 指出，运营者可以向设备推送任何他们想要的代码。它发现了超过一百万台受感染设备。

2025 年 6 月 5 日，FBI 互联网犯罪投诉中心发布了一则公共服务公告。公告警告说，犯罪分子通过电视流媒体盒子、数字投影仪、加装的车载信息娱乐系统和数码相框等受入侵的设备进入家庭网络，原因要么是设备在购买前就带有恶意软件，要么是设备下载了带后门的必需应用，通常发生在设置过程中。FBI 表示，该僵尸网络由数百万台受感染设备组成，其中大多数在中国制造，受感染设备可能成为用于犯罪活动的住宅代理服务的一部分。

2025 年 7 月 17 日，Google 表示已在纽约联邦法院起诉该僵尸网络的运营者。它表示，BADBOX 2.0 已入侵超过 1000 万台运行 Android 开源项目的未认证设备，这些设备缺少 Google 的安全保护；它还更新了 Google Play Protect，以自动拦截与 BADBOX 相关的应用。The Hacker News 报道，诉讼针对的是 25 名未具名的在华个人或实体。

## 受影响的人群

HUMAN 称，受感染设备是运行 Android 开源项目的较低价、无品牌、未认证的平板电脑、电视盒子、投影仪及类似设备，而不是 Android TV OS 设备或经 Play Protect 认证的 Android 设备。它观察到来自 222 个国家和地区的与 BADBOX 2.0 相关的流量；在其观察到的受感染设备中，超过三分之一位于巴西，其次是美国、墨西哥和阿根廷。

## 个人可以做什么

FBI 列出了可能表明设备受感染的迹象：设备要求关闭 Google Play Protect；被宣传为已解锁或能看免费内容的普通电视流媒体设备；品牌无法辨认的设备；未获 Play Protect 认证的 Android 设备；可疑的应用市场；以及无法解释的网络流量。它敦促人们检查家庭网络中的设备，考虑断开可疑设备，避免使用宣传免费流媒体的非官方市场中的应用，并保持软件和固件为最新。

## 存在争议或尚不清楚之处

FBI 指出，单一迹象本身并不能证明存在恶意活动。关于运营者的说法是 Google 在诉讼中的指控，而不是法院的认定。不同来源和时间给出的数字不同：HUMAN 在 2025 年 3 月的报告中称超过一百万台，Google 在 2025 年 7 月宣布起诉时称超过 1000 万台。

## 来源

- FBI Internet Crime Complaint Center，[Home Internet Connected Devices Facilitate Criminal Activity (I-060525-PSA)](https://www.ic3.gov/PSA/2025/PSA250605)，2025 年 6 月 5 日。
- Google，[We're taking legal action against the BadBox 2.0 botnet](https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/)，2025 年 7 月 17 日。
- HUMAN Security，[HUMAN Exposes BADBOX 2.0 Scheme Infecting 1 Million Off-Brand Android Open Source Project Devices](https://finance.yahoo.com/news/human-exposes-badbox-2-0-110000595.html)，新闻稿，2025 年 3 月 5 日。
- CSO Online，[Badbox Android botnet disrupted through coordinated threat hunting](https://www.csoonline.com/article/3840157/badbox-android-botnet-disrupted-through-coordinated-threat-hunting.html)，2025 年 3 月 6 日。
- The Hacker News，[BADBOX 2.0 Botnet Infects 1 Million Android Devices for Ad Fraud and Proxy Abuse](https://thehackernews.com/2025/03/badbox-20-botnet-infects-1-million.html)，2025 年 3 月 18 日。
- heise online，[Badbox 2.0: One million infected devices in the botnet](https://www.heise.de/en/news/Badbox-2-0-One-million-infected-devices-in-the-botnet-10327412.html)，2025 年 3 月 25 日。
- The Hacker News，[Google Sues 25 Chinese Entities Over BADBOX 2.0 Botnet Affecting 10M Android Devices](https://thehackernews.com/2025/07/google-sues-25-chinese-entities-over.html)，2025 年 7 月 18 日。
