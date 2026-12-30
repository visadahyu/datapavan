---
title: "Zscaler 报告：Google Play 上曾有 215 款恶意应用，安装量约 1000 万次"
date: 2026-12-17
categories: ["malware"]
params:
  head: "Zscaler：Google Play 上曾有 215 款恶意应用"
  source: "Zscaler ThreatLabz"
  link: "https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/"
  what: "安全公司 Zscaler 于 12 月 17 日表示，其研究人员在 Google Play 上发现了 215 款恶意应用，并已报告给 Google；这些应用在 2025 年 7 月至 2026 年 6 月间总共被安装约 1000 万次。其中大多数是广告软件或恶意软件家族 Joker 的变种。在某些情况下，银行恶意软件 Anatsa 的幕后人员先发布一款无害的应用，之后再通过更新把它变成恶意应用。报告还描述了攻击者如何尝试用 AI 编写恶意软件、制作提供恶意软件的网页，以及判断在受感染的手机上该做什么。"
  why: "在官方商店上架并不能证明应用是安全的，而安装时无害的应用也可能随着更新而改变。报告没有列出这 215 款应用中的任何一款，因此你无法用它来检查自己的手机。你可以检查的是自己的应用拥有哪些权限。报告列为高风险的权限包括：无障碍权限、读取通知、短信、显示在其他应用的上层，以及安装其他应用。"
  disputed: "Zscaler 向各类组织销售安全产品，它关于已拦截恶意软件的数字来自自己的云服务，而不是所有 Android 手机。在各来源中没有找到 Google 对这份报告的回应。AI 案例尚处于早期：报告自己用的说法是试验，而它关于恶意软件 BTMOB 的发现只基于一个样本。"
---

## 背景

ThreatLabz 是 Zscaler 的研究团队。它在 2025 年 11 月的报告中统计出 Google Play 上有 239 款恶意应用。新报告包含两组不同的数字。一组是 2025 年 7 月至 2026 年 6 月 Google Play 上的应用统计。另一组是 2025 年 9 月至 2026 年 8 月 Zscaler 为其客户拦截的流量。

在这些流量中，被拦截的 Android 恶意软件比上一年减少 26.1%，降至近 2200 万次事务。与金融诈骗有关的活动增加了 176.5%。

## 事件经过

在 Google Play 上，报告发现了：

- **Joker，** 占威胁的 45.1%。其运营者通过弄到手的开发者账号发布大量应用。一些变种带有隐藏代码，会窃取登录验证码。许多 Joker 应用被下架的时间比往年更早。
- **广告软件，** 占 39.5%，但安装量最多：超过 600 万次。
- **被归类为 FakeApp 的应用，** 安装量超过 140 万次。
- **Anatsa，** 应用数量相对较少，安装量却约有 100 万次。在某些情况下，第一个版本无法使用互联网。一次更新加入了这项权限，此后该应用就能下载其恶意部分。

这 215 款应用中，62.3% 属于工具类。其他的归在个性化、摄影和通讯等类别。

报告举出了四个使用 AI 的例子：

- BTMOB 是一种出租给犯罪分子的远程控制恶意软件，它的一个样本会向服务器查询有哪些 AI 模型和设备控制工具可用。ThreatLabz 认为，这说明其开发者正在探索这种想法。
- Gangsta RAT 在拉丁美洲通过冒充银行和防诈骗服务的应用传播，它的一部分似乎是用 AI 编程工具编写的。
- 数百个用 AI 工具制作的网页，从虚假博彩到银行恶意软件，提供 Android 应用下载。
- ESET 于 2026 年 2 月介绍的 PromptSpy，会把屏幕内容的描述发送给 Google 的 Gemini，并按照其指示防止自己被关闭。ESET 没有在其用户的设备上见过它，并表示它可能只是概念验证。不过，它没有排除实际使用的可能：它发现了一个可能提供过这款恶意软件的网站，而且这次活动似乎主要针对阿根廷的用户。

## 受影响的人群

这份报告谈的是 Android，既包括来自 Google Play 的应用，也包括从网页安装的应用。在 Zscaler 观察到的恶意软件活动中，美国（30.4%）和印度（24.8%）合计占一半以上，其次是墨西哥。这些比例描述的是 Zscaler 所看到的流量，而不是某个国家每位 Android 用户的风险。

## 个人可以做什么

Zscaler 的建议是写给各类组织的。放到个人的手机上，可以归结为：

- 在 Android 的设置中，查看哪些应用拥有无障碍权限、可以读取通知、可以显示在其他应用的上层或可以安装其他应用，以及哪些应用拥有短信权限。如果应用并不需要，就收回该权限。
- 当你已有的应用在更新后要求其中某项权限时，再检查一遍。
- 不要通过短信、WhatsApp 或 Telegram 消息中的链接、广告或你不了解的网站安装应用。
- 如果某个网页告诉你下载后要更改哪些 Android 设置，请提高警惕；对于催促你立即行动的积分奖励、银行提醒、退款或税务消息，也要提高警惕。

ESET 补充说，在装有 Google Play 服务的设备上默认开启的 Google Play Protect 可以防范 PromptSpy 的已知版本。

## 存在争议或尚不清楚之处

报告没有说明这 215 款应用是否都已下架。安装次数并不能说明有多少人受到损害。

## 来源

- Zscaler ThreatLabz，[ThreatLabz 2026 Mobile Report: How AI Is Reshaping Android Malware](https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware)，2026 年 12 月 17 日。
- Help Net Security，[Cybercriminals find new ways to weaponize AI in Android malware](https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/)，2026 年 12 月 24 日。
- ESET，[PromptSpy ushers in the era of Android threats using GenAI](https://www.welivesecurity.com/en/eset-research/promptspy-ushers-in-era-android-threats-using-genai/)，2026 年 2 月 19 日。
- Zscaler ThreatLabz，[Industry Attacks Surge, Mobile Malware Spreads: The ThreatLabz 2025 Mobile, IoT & OT Report](https://www.zscaler.com/blogs/security-research/industry-attacks-surge-mobile-malware-spreads-threatlabz-2025-mobile-iot-ot)，2025 年 11 月 5 日。
