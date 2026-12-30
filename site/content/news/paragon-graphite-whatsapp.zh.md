---
title: "WhatsApp 就 Paragon 间谍软件警告约 90 人；在 Android 手机上发现痕迹"
date: 2025-01-31
categories: ["spyware"]
params:
  head: "WhatsApp 就 Paragon 间谍软件警告约 90 人"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html"
  what: "WhatsApp 在阻止了一次无需点按的攻击后，通知了约 90 个它认为遭到 Paragon 的 Graphite 针对的账号，其中包括记者和公民社会成员。公民实验室（Citizen Lab）后来报告称，在意大利的 Android 手机上发现了感染迹象。"
  why: "公民实验室指出，Android 的日志记录比较零散，所以没有发现痕迹并不能证明手机从未被感染。"
  disputed: "Paragon 的董事长称公民实验室的摘要有几处不准确，但没有具体指出。意大利政府起初否认知情，后来证实自己是 Paragon 的客户，且其情报部门曾使用 Graphite，并否认针对记者。"
---

## 背景

Paragon Solutions 于 2019 年在以色列成立，向各国政府出售名为 Graphite 的间谍软件。它自称与 NSO Group 等供应商不同，设有防止滥用的保障措施；公民实验室指出，该公司一名高管曾在 2021 年表示，只会把产品卖给尊重基本权利的政府。据 The Hacker News 报道，它于 2024 年 12 月被美国投资集团 AE Industrial Partners 收购。

## 事件经过

公民实验室绘制了其认为属于 Graphite 的服务器基础设施图谱，并把详情分享给了 Meta；Meta 表示这些信息对其调查起到了关键作用。随后，WhatsApp 发现并阻止了一个无需目标进行任何操作的 Paragon 漏洞利用程序。The Hacker News 报道，WhatsApp 于 2024 年 12 月化解了这次攻击，据怀疑，攻击涉及一个发送给被拉进 WhatsApp 群组的人的特制 PDF 文件。2025 年 1 月 31 日，WhatsApp 通知了约 90 个它认为遭到攻击的账户，其中包括二十多个国家的记者和公民社会成员，并向 Paragon 发出了停止侵权函。

2025 年 3 月 19 日，公民实验室发布了“Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations”。报告分析了意大利三名收到 WhatsApp 通知的人的 Android 手机：一名记者，以及一个在海上救助移民的组织的两名成员。公民实验室利用一种它称为 BIGPRETZEL 的 Android 取证痕迹（WhatsApp 确认认为它与 Paragon 有关），在三部手机中的两部上发现了感染迹象。在其中一部手机上，该间谍软件在 2024 年 12 月 22 日至 2025 年 1 月 31 日之间的多个日期运行过，还感染了另外两个应用，其中包括一款热门即时通讯应用。报告还识别出 Graphite 在澳大利亚、加拿大、塞浦路斯、丹麦、以色列和新加坡的疑似部署，以及与加拿大安大略省警察可能存在的关联。

## 受影响的人群

WhatsApp 通知过的、分布在许多国家的 WhatsApp 用户；意大利政府表示，其中有七名意大利公民，被攻击的电话号码与多个欧洲国家有关。公民实验室的取证结果涉及意大利的 Android 手机。它还分析了一名与意大利目标密切合作、曾收到苹果威胁通知的人的 iPhone，发现 2024 年 6 月有人试图用一种新型间谍软件感染它，苹果表示已在 iOS 18 中修补；这次尝试是否出自 Paragon 尚未确定。

## 个人可以做什么

据 The Hacker News 报道，WhatsApp 已通知受影响的用户，并向他们提供了如何保护自己的信息。公民实验室为收到通知的公民社会人士提供自愿的取证分析。公民实验室警告说，Android 的日志记录是零散的：在手机上找不到 BIGPRETZEL 痕迹并不能证明它没有被入侵，因为相关日志可能没有被记录下来，或已被覆盖。

## 存在争议或尚不清楚之处

Paragon 的执行董事长对公民实验室表示，其报告摘要中有“几处不准确”，但即使被追问也没有说明是哪些。意大利政府起初在 2025 年 2 月 6 日否认知情。2 月 12 日，一名部长证实政府是 Paragon 的客户，对外情报机构 AISE 的负责人则在议会委员会上表示，其机构使用过 Graphite，但否认监视过记者和活动人士。政府后来表示，已与 Paragon 共同暂停使用，等待调查结果。是谁对收到通知的人发动了攻击、这场行动持续了多久，目前不得而知。

## 来源

- Citizen Lab，[Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations](https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/)，2025 年 3 月 19 日。
- The Hacker News，[Meta Confirms Zero-Click WhatsApp Spyware Attack Targeting 90 Journalists, Activists](https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html)，2025 年 2 月 1 日，有更新。
