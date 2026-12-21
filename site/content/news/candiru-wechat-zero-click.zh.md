---
title: "公民实验室发现一个针对 Android 版 WeChat 的零点击漏洞利用程序，似乎出自 Candiru；已在 8.0.80 中修复"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "公民实验室（Citizen Lab）12 月 17 日报告称，间谍软件公司 Candiru 似乎制作了一个漏洞利用程序，可在 Android 版 WeChat 内以该应用的全部权限运行代码。一个经过构造的头像链接和一条好友请求会触发 WeChat 服务器上的两个漏洞和应用中的四个漏洞，其中一个位于过时的 SQLCipher 库副本中；受害者只需打开 WeChat 或切换回该应用。公民实验室在一台似乎由 Candiru 运营的服务器上发现了该漏洞利用程序的控制台和日志。日志显示，该漏洞利用程序曾针对以色列、芬兰、中国和也门的号码发起攻击，但公民实验室评估认为，这台服务器很可能并非由 Candiru 的客户使用，可能用于开发、测试或产品演示。"
  why: "公民实验室于 10 月 1 日告知腾讯，并核实该攻击链最迟在 10 月 10 日已在 WeChat 服务器端被阻断。公民实验室还发现，从 Google Play 安装的应用同样存在漏洞。应用端的修复最先出现在重新发布的 8.0.79 中，之后见于 8.0.80 及之后的版本。公民实验室敦促用户安装最新更新；The Hacker News 建议确认版本为 8.0.80 或更高，因为仅凭 8.0.79 这一版本号无法判断手机运行的是哪个构建。忽略或拒绝该好友请求都起不到防护作用。"
  disputed: "据 The Hacker News 报道，腾讯对 WIRED 表示，影响有限，已实施完整修复，用户无需采取任何行动；腾讯没有给出任何数字。无论是日志还是公民实验室的报告，都未表明有任何手机被感染；是否曾有客户用该漏洞利用程序攻击真实的人，目前不得而知。2025 年收购 Candiru 资产的 Integrity Partners 没有回应 WIRED。"
---
