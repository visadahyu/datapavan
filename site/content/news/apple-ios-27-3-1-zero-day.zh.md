---
title: "iOS 27.3.1 修复一个可能已被用于针对 iPhone 定向攻击的备份漏洞"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "iOS 27.3.1 修复可能已被利用的 iPhone 漏洞"
  source: "Apple"
  link: "https://support.apple.com/en-us/150281"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html"
  what: "12 月 21 日，苹果发布了 iOS 27.3.1 和 iPadOS 27.3.1，修复了 iPhone 和 iPad 备份组件中的一个漏洞；据苹果称，该漏洞可能已被用来攻击特定的人。一个特制的数据库文件可以让设备运行攻击者的代码（CVE-2026-145459）。同一更新还修复了证书检查中的一个缺陷，控制网络的人可能借此截取流量（CVE-2026-114015），以及一处泄露，即在“专用代理”开启时网站仍可能得知用户的 IP 地址（CVE-2026-145443）。"
  why: "手机通过检查证书来确认自己连接的是真正的网站或服务，因此这个缺陷可能让控制网络的人插在两者之间。苹果也为较旧的设备修复了它，见于 iOS 和 iPadOS 18.7.13、iPadOS 26.7.5 以及 iPadOS 17.7.12。这些版本的页面只列出了这一项修复，没有另外两项。"
  disputed: "苹果没有说明谁遭到了攻击、攻击者是谁、发生了多少次。The Hacker News 根据公民实验室参与报告备份漏洞这一点，推断可能涉及雇佣型间谍软件；苹果并没有这样说。证书缺陷自 2018 年起就存在于设备中，这是一位外部研究员的估计。因“专用代理”泄露而获得致谢的两位研究员之一 Tommy Mysk 说，27.3.1 修复了该泄露，但手机的 DNS 设置仍可能泄露。"
---

## 背景

零日漏洞是指在修复出现之前就已被攻击者利用的漏洞。苹果对这类事件说得很少：按照惯例，在完成调查并提供修复之前，它不会讨论安全问题。

TLS 是在传输途中保护网页和应用流量的加密技术。只有当手机检查证书，也就是对方确为其所声称者的证明时，它才能起作用。

“专用代理”是付费订阅 iCloud+ 的一部分。它让 Safari 浏览器的流量经过两个中继，使网站看不到用户的 IP 地址。

## 事件经过

2026 年 12 月 21 日，苹果在 iOS 27.3.1 和 iPadOS 27.3.1 中公布了三项修复：

- **备份漏洞**（CVE-2026-145459），位于名为 MobileBackup 的组件中。处理特制的 SQLite 数据库（一种常见的应用数据文件格式）时，可能会运行攻击者的代码。苹果称，它获悉有报告指出，在 iOS 27.3 之前的版本上，该漏洞可能已被用于“一次针对特定目标个人的极其复杂的攻击”。苹果将发现归功于 OpenAI 的 Maddie Stone 和公民实验室的 Bill Marczak。
- **证书缺陷**（CVE-2026-114015），位于 boringssl 组件中。苹果称，处于特权网络位置的攻击者可能能够截取流量。Supernetworks 创始人 Alex Radocea 研究了这项修复：当第一张证书，也就是标明网站身份的那张，无法读取时，代码会继续执行，并照样接受它。
- **“专用代理”泄露**（CVE-2026-145443），位于 Safari 浏览器的引擎 WebKit 中。在“专用代理”开启时，网站仍可能得知用户的 IP 地址。研究员 Talal Haj Bakry 和 Tommy Mysk 曾报告过同一处泄露，苹果在 iOS 26.6.1 中作了修复；The Hacker News 于 12 月 15 日撰文称，它随 iOS 27.3 再度出现。

12 月 22 日，美国网络安全机构 CISA 将备份漏洞列入其已知被利用漏洞清单。The Hacker News 称，美国联邦民事机构须在 12 月 25 日前安装修复。

## 受影响的人群

- 三项修复全部包含，见于 27.3.1：iPhone 11 及后续机型；iPad Pro 12.9 英寸第 4 代及后续机型、iPad Pro 11 英寸第 2 代及后续机型、iPad Air 第 4 代及后续机型、iPad 第 9 代及后续机型，以及 iPad mini 第 6 代及后续机型。
- 仅含证书修复，见于 iOS 和 iPadOS 18.7.13：iPhone XS、XS Max 和 XR，以及 iPad 第 7 代。
- 仅含证书修复，见于 iPadOS 26.7.5：iPad Pro 12.9 英寸第 3 代、iPad Pro 11 英寸第 1 代、iPad Air 第 3 代、iPad 第 8 代和 iPad mini 第 5 代。
- 仅含证书修复，见于 iPadOS 17.7.12：iPad Pro 12.9 英寸第 2 代、iPad Pro 10.5 英寸和 iPad 第 6 代。

The Hacker News 还列出了苹果的 Mac、手表、电视及其他系统中针对证书缺陷的修复。

## 个人可以做什么

安装为设备提供的更新：27.3.1，或上面与较旧机型对应的版本。BleepingComputer 建议尽快安装，尽管已知的攻击只针对少数人。在苹果当天的更新清单中，没有适用于 iPhone 的 iOS 26 版本，只有一个适用于 iPad 的版本。

## 存在争议或尚不清楚之处

苹果没有提供攻击或其目标的任何细节。认为这是针对公民社会成员的雇佣型间谍软件，是 The Hacker News 的推断，并非苹果的说法。苹果关于较旧版本的页面没有说明这些版本中是否存在备份漏洞或“专用代理”泄露。

Radocea 把证书缺陷与苹果在 2014 年的严重漏洞“goto fail”相提并论，并估计它自 2018 年起就存在于设备中。苹果没有给出这样的日期，也没有说这个缺陷曾被利用。Mysk 告诉 The Hacker News，更新之后，预先查询网站名称的请求仍会暴露 iPhone 的 DNS 设置。

## 来源

- Apple，[About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281)，2026 年 12 月 21 日。
- The Hacker News，[Apple Patches iPhone Zero-Day Vulnerability Suspected of Exploitation in Targeted Attacks](https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html)，2026 年 12 月 22 日。
- Apple，[About the security content of iPadOS 26.7.5](https://support.apple.com/en-us/150282)，2026 年 12 月 21 日。
- Apple，[About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283)，2026 年 12 月 21 日。
- Apple，[About the security content of iPadOS 17.7.12](https://support.apple.com/en-us/150284)，2026 年 12 月 21 日。
- Apple，[Apple security releases](https://support.apple.com/en-us/100100)，2026 年 12 月 23 日查阅。
- BleepingComputer，[Apple patches MobileBackup zero-day flaw exploited in attacks](https://www.bleepingcomputer.com/news/security/apple-patches-mobilebackup-zero-day-flaw-exploited-in-attacks/)，2026 年 12 月 22 日。
- Supernetworks，[Apple TLS is bugged, yet again](https://www.supernetworks.org/pages/blog/never-a-boring-ssl)，作者 Alex Radocea，2026 年 12 月 21 日。
- The Hacker News，[Apple iOS 27.3 Brings Back iCloud Private Relay Bug Exposing Real IP Addresses](https://thehackernews.com/2026/12/apple-ios-273-brings-back-icloud.html)，2026 年 12 月 15 日。
- CISA，[CISA Adds Two Known Exploited Vulnerabilities to Catalog](https://www.cisa.gov/news-events/alerts/2026/12/22/cisa-adds-two-known-exploited-vulnerabilities-catalog)，2026 年 12 月 22 日。
