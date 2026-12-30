---
title: "公民实验室发现一个针对 Android 版 WeChat 的零点击漏洞利用程序，似乎出自 Candiru；已在 8.0.80 中修复"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  head: "Android 版 WeChat 零点击漏洞利用，8.0.80 已修复"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "公民实验室（Citizen Lab）12 月 17 日报告称，间谍软件公司 Candiru 似乎制作了一个漏洞利用程序，可在 Android 版 WeChat 内以该应用的全部权限运行代码。一个经过构造的头像链接和一条好友请求会触发 WeChat 服务器上的两个漏洞和应用中的四个漏洞，其中一个位于过时的 SQLCipher 库副本中；受害者只需打开 WeChat 或切换回该应用。公民实验室在一台似乎由 Candiru 运营的服务器上发现了该漏洞利用程序的控制台和日志。日志显示，该漏洞利用程序曾针对以色列、芬兰、中国和也门的号码发起攻击，但公民实验室评估认为，这台服务器很可能并非由 Candiru 的客户使用，可能用于开发、测试或产品演示。"
  why: "公民实验室于 10 月 1 日告知腾讯，并核实该攻击链最迟在 10 月 10 日已在 WeChat 服务器端被阻断。公民实验室还发现，从 Google Play 安装的应用同样存在漏洞。应用端的修复最先出现在重新发布的 8.0.79 中，之后见于 8.0.80 及之后的版本。公民实验室敦促用户安装最新更新；The Hacker News 建议确认版本为 8.0.80 或更高，因为仅凭 8.0.79 这一版本号无法判断手机运行的是哪个构建。忽略或拒绝该好友请求都起不到防护作用。"
  disputed: "据 The Hacker News 报道，腾讯对 WIRED 表示，影响有限，已实施完整修复，用户无需采取任何行动；腾讯没有给出任何数字。无论是日志还是公民实验室的报告，都未表明有任何手机被感染；是否曾有客户用该漏洞利用程序攻击真实的人，目前不得而知。2025 年收购 Candiru 资产的 Integrity Partners 没有回应 WIRED。"
---

## 背景

WeChat 及其面向中国大陆用户的姊妹应用微信是即时通讯应用，同时也承载通话、支付、游戏和第三方小程序；其开发者腾讯表示，两者的月活跃用户超过 14 亿。Candiru 是一家间谍软件公司。零点击漏洞利用是指不需要目标进行任何点击或回复的漏洞利用。

## 事件经过

2026 年 12 月 17 日，多伦多大学公民实验室发布了一份题为 BADFRIEND 的报告。2026 年 9 月下旬，其研究人员在为此前一份报告追踪 Candiru 的服务器时，在以色列发现了一台服务器，上面显示一个标题为“Panel – WeChat Server”的页面。该面板似乎允许任何访问者对任意 WeChat 号码发起漏洞利用；公民实验室没有测试这一点，但面板暴露了日志，从中大体可以看出所利用的漏洞。公民实验室随后自行针对从 WeChat 官网下载的 8.0.79 版和从 Google Play 下载的 8.0.77 版完整运行了整条攻击链，并成功让自己的代码运行。

这条攻击链共六步，利用了 WeChat 服务器上的两个漏洞和 Android 应用中的四个漏洞：

1. 攻击者把自己公开头像的 URL 设为包含引号的文本，服务器接受了它。
2. 攻击者向目标发送好友请求。服务器把原始 URL 复制进它发出的消息里，让攻击者得以加入自己的一个字段。
3. 目标的应用在未作转义的情况下把这个字段放进数据库查询，让攻击者得以注入数据库命令。
4. WeChat 所带的过时 SQLCipher 库副本中有一个缺陷（SQLCipher 已于 2026 年 4 月 28 日在 4.15.0 版中修复，CVE-2026-51936），让这些命令得以写入应用的数据库，并把攻击者服务器上的文件加入下载队列。
5. 目标打开或返回 WeChat 时，下载随即执行；一个路径漏洞和一个有缺陷的完整性检查让这些文件得以替换 WeChat 内置网页组件 XWeb 的部分内容。
6. 下次打开时，WeChat 加载了攻击者的版本，其代码随后以 WeChat 的全部权限运行。

公民实验室称，目标唯一需要做的就是打开 WeChat 或将其切回前台。不过，被替换的 XWeb 只有在曾经打开过 WeChat 小程序的账号上才会自动加载，这一标记由 WeChat 的服务器保存；在全新账号上则不会。The Hacker News 指出，忽略或拒绝好友请求都无法起到防护作用。

公民实验室于 2026 年 10 月 1 日通知了腾讯。客户端修复最先出现在 10 月 8 日重新发布的 8.0.79 版本中；10 月 10 日，公民实验室确认服务器端问题已得到缓解或修复；包含这些修复的首个正式版本 8.0.80 于 10 月 28 日发布。

## 受影响的人群

这条攻击链针对的是 Android 版 WeChat。公民实验室在从 WeChat 官网下载的 8.0.79 版和从 Google Play 下载的 8.0.77 版上确认了它。面板日志显示，该漏洞利用曾被用于以色列、芬兰、中国和也门的电话号码。报告没有说明受影响的版本最早可追溯到哪个版本。

## 个人可以做什么

公民实验室敦促所有用户安装 WeChat 的最新更新。The Hacker News 指出，版本号 8.0.79 无法表明手机上运行的是原版还是已修复的重新发布版，确认使用 8.0.80 或更高版本才是更可靠的检查方式。

## 存在争议或尚不清楚之处

公民实验室评估认为，它发现的那台服务器很可能并非由 Candiru 的客户使用，而可能用于开发、测试或演示；其日志和报告都没有显示有任何手机被感染，也不清楚是否有客户曾对真实的人使用过这一漏洞利用。据 The Hacker News 报道，腾讯对 WIRED 表示“影响有限”，完整修复已经到位，用户无需采取任何行动；腾讯没有给出任何数字。2025 年收购 Candiru 资产的 Integrity Partners 没有回应 WIRED。The Hacker News 补充说，报告没有说明仅靠服务器端的更改能否完全保护仍在使用旧版本的手机。

## 来源

- Citizen Lab，[BADFRIEND: A Look at Candiru's In-the-Wild Zero-Click Exploit Against Android WeChat Users](https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/)（第 197 号报告），2026 年 12 月 17 日。
- The Hacker News，[Candiru-Linked WeChat Exploit Enabled Zero-Click Code Execution on Android via Friend Requests](https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html)，2026 年 12 月 17 日。
