---
title: "公民实验室在泰国反对派领袖的 iPhone 上发现 Paragon 间谍软件"
date: 2026-12-10
categories: ["spyware"]
params:
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/thai-opposition-leader-hacked-with-paragon-spyware-during-2026-elections/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/thai-opposition-leaders-iphone-hacked.html"
  what: "公民实验室（Citizen Lab）应 Natthaphong Ruengpanyawut 本人请求分析了这位泰国反对党人民党领袖的 iPhone，并以高置信度发现了 Paragon 的间谍软件。这部手机在 2026 年 2 月 4 日和 9 日前后、选举期间被感染，并在 3 月、5 月和 6 月借助首次感染对操作系统所做的修改再次遭到利用。该间谍软件可以上传通话记录以及 Signal 和 WhatsApp 聊天内容。"
  why: "公民实验室称，苹果后来的更改缓解了这些入侵途径，但已安装在手机上的间谍软件被设置为可在重启和 iOS 更新后继续存在。"
  disputed: "公民实验室没有点名 Paragon 的客户，并称分析仍在进行。Paragon 没有回应路透社的置评请求。11 月，在这位反对派领袖公布苹果的威胁通知后，一名政府发言人驳斥了其政党关于国家是幕后黑手的暗示。"
---

## 背景

The Hacker News 指出，Paragon 是一家在以色列创立、自 2024 年起归一家美国私募股权公司所有的间谍软件供应商。多伦多大学公民实验室于 2025 年在意大利的案件中首次确认了 Paragon 感染，并在那些案件中识别出了它在本案中使用的痕迹。2025 年 3 月，它把澳大利亚、加拿大、塞浦路斯、丹麦、以色列和新加坡列为 Paragon 的疑似客户；泰国不在这份名单上。2022 年，公民实验室曾发现，2020 年至 2021 年间至少有 30 名泰国活动人士、学者、律师和非政府组织工作人员遭到 NSO Group 的 Pegasus 入侵。

## 事件经过

2026 年 11 月 3 日，泰国反对党人民党领袖 Natthaphong Ruengpanyawut 发布了一则苹果通知的截图，通知称他正成为雇佣间谍软件攻击的目标。公民实验室应他的请求分析了他的 iPhone，并在征得他同意后，于 2026 年 12 月 10 日与泰国团体 iLaw 和 Digital Reach 合作发布了调查结果。

公民实验室以高置信度将此次入侵归于 Paragon 的间谍软件，依据是它最初在意大利案件中发现的两项指标：一种它称为 PRETZELBATH 的活动模式，以及一组它称为 PRETZELBASKET 的对 iOS 的持久性修改。它发现了 2026 年 2 月 4 日前后（即其政党选前最后一次集会的前两天）和 2 月 9 日（选举后一天）的感染。它还发现了另外三次漏洞利用，时间分别在 2026 年 3 月 13 日、5 月 19 日和 6 月 26 日前后，每次都临近某个政治事件；这几次利用依赖于 2 月的感染对手机操作系统文件所做的修改。公民实验室评估认为，从 2 月起直到 2026 年 11 月开始收集证据时，甚至可能在此之后，操作者都可能一直保有不间断的访问权限。

该间谍软件可以利用 iOS 的功能持续监视手机，包括上传通话记录以及 Signal 和 WhatsApp 等应用中的聊天消息。它的部分功能，包括窃取消息，被设置为能在重启和 iOS 更新后继续存在。设备上还发现了一个公民实验室认为与攻击者有关的泰国电话号码，并与 2 月的感染关联起来。

## 受影响的人群

报告涉及一部 iPhone，即泰国主要反对党领袖的手机。The Hacker News 报道，前总理 Abhisit Vejjajiva 表示他也收到了苹果的类似警告；他的情况涉及哪种间谍软件尚不清楚。

## 个人可以做什么

公民实验室评估认为，2 月的访问是通过苹果的一项服务实现的（它没有点名该服务），而苹果此后所做的更改减轻了这些入侵途径的风险。The Hacker News 的结论是，及时更新 iOS 是这些发现所支持的防御措施，同时也指出，这部手机上的间谍软件一旦安装，就被设置为能在更新后继续存在。

## 存在争议或尚不清楚之处

公民实验室没有将此次感染归于 Paragon 的某个特定客户，并表示调查仍在继续。之后三次漏洞利用的目的尚未查明；它们可能用于更新植入程序、清除痕迹或加载新功能。11 月，人民党暗示这次攻击背后可能是国家，一名政府发言人对此予以否认。The Hacker News 援引路透社报道称，政府没有立即回应新的调查结果，Paragon 也没有回复路透社的置评请求。苹果没有直接谈及泰国的案件，只表示其通知旨在告知面临风险的人，同时不惊动攻击者。

## 来源

- Citizen Lab，[Thai Opposition Leader Hacked With Paragon Spyware During 2026 Elections](https://citizenlab.ca/research/thai-opposition-leader-hacked-with-paragon-spyware-during-2026-elections/)（Citizen Lab Brief），2026 年 12 月 10 日。
- The Hacker News，[Thai Opposition Leader's iPhone Hacked With Spyware Built to Survive Reboots and iOS Updates](https://thehackernews.com/2026/12/thai-opposition-leaders-iphone-hacked.html)，2026 年 12 月 11 日。
