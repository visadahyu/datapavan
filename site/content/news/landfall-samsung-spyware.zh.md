---
title: "LANDFALL 间谍软件通过图像处理漏洞针对三星 Galaxy 手机"
date: 2025-11-07
categories: ["spyware", "flaws"]
params:
  source: "Unit 42, Palo Alto Networks"
  link: "https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/"
  source2: "TechCrunch"
  link2: "https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/"
  what: "Palo Alto Networks 的 Unit 42 发现了一种通过畸形图像文件发送的 Android 间谍软件，它利用了三星的一个漏洞，该漏洞已于 2025 年 4 月修复。样本的时间可追溯到 2024 年 7 月。其代码指向录音以及窃取位置、照片和消息。投递可能无需点按；这一点尚未证实。"
  why: "该漏洞位于三星自己的图像库中，修复只能通过安全更新送达手机。"
  disputed: "Unit 42 尚未将其归因于任何供应商或政府。开发者和受害者数量不明。"
---

## 背景

手机会自动解码图片，例如在聊天中显示预览，因此图片库中的漏洞可能让一张特制的图片执行代码。2025 年 8 月，苹果修复了 CVE-2025-43300，这是其处理 DNG 图片（一种原始照片格式）时的一个漏洞，据报道攻击者曾利用过它；同月，一条涉及苹果设备和 WhatsApp 的漏洞利用链引起了关注。Palo Alto Networks 旗下 Unit 42 的研究人员在寻找那个 iOS 漏洞利用程序的样本时，发现了另外的东西。

## 事件经过

2025 年 11 月 7 日，Unit 42 发布了对 LANDFALL 的分析，这是一款专为三星 Galaxy 手机打造的 Android 间谍软件。它隐藏在格式异常的 DNG 图片文件中，这些文件利用了三星图像处理库中的漏洞 CVE-2025-21042。这些文件在 2024 年至 2025 年初陆续被上传到恶意软件扫描服务 VirusTotal；最早的可追溯到 2024 年 7 月。它们的文件名，例如“WhatsApp Image 2025-02-10 at 4.54.17 PM.jpeg”，表明它们是通过 WhatsApp 发送的。Unit 42 没有在 WhatsApp 本身发现任何未知漏洞。

在三星因收到攻击报告而于 2025 年 4 月修复该漏洞之前，它已在野外被利用。2025 年 9 月，三星又修复了同一个库中的第二个漏洞 CVE-2025-21043。Unit 42 称 LANDFALL 属于商业级间谍软件。它分析的部分是一个加载器，可以收集设备和 SIM 卡的详细信息并加载更多组件；其代码显示它能录制麦克风和通话、追踪位置，并窃取照片、联系人、通话记录、消息、文件和浏览历史。Unit 42 没有获得后续阶段的组件，因此这些能力是从代码中读出的，并非都看到实际运行。

## 受影响的人群

三星 Galaxy 手机。该间谍软件的代码中列出了 Galaxy S22、S23 和 S24 系列以及 Z Fold4 和 Z Flip4。Unit 42 的 Itay Cohen 对 TechCrunch 表示，该漏洞可能也存在于其他 Galaxy 型号上，并影响 Android 13 至 15。VirusTotal 的数据显示，可能的目标位于伊拉克、伊朗、土耳其和摩洛哥；土耳其国家计算机应急响应小组 USOM 已把 LANDFALL 服务器的 IP 地址列为恶意地址。Unit 42 将其描述为针对中东的定向活动，Cohen 则称这是针对特定人员的精准攻击，而不是大规模传播的恶意软件。

## 个人可以做什么

Unit 42 表示，该漏洞自 2025 年 4 月起已被修补，因此目前的三星用户不存在持续的风险，而 2025 年 9 月的修复又增加了针对此类攻击的防护。

## 存在争议或尚不清楚之处

Unit 42 无法将 LANDFALL 归于某个已知的间谍软件供应商或政府。它指出，其服务器和域名模式与 Stealth Falcon 相似，这是一个此前被发现以中东人士为攻击目标的团体；该间谍软件还自称“Bridge Head”，这是几家间谍软件公司为其加载器使用的名称；但 Unit 42 表示，这两点都不构成直接关联。投递过程是否完全不需要受害者点击尚未得到证实：Unit 42 说可能涉及零点击投递。谁开发了该间谍软件、有多少人成为目标，目前都不清楚。三星没有回复 TechCrunch。

## 来源

- Unit 42, Palo Alto Networks，[LANDFALL: New Commercial-Grade Android Spyware in Exploit Chain Targeting Samsung Devices](https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/)，2025 年 11 月 7 日。
- TechCrunch，['Landfall' spyware abused zero-day to hack Samsung Galaxy phones](https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/)，2025 年 11 月 7 日。
