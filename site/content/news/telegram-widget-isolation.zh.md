---
title: "Telegram 在一个其首席执行官否认存在的漏洞被报告之后，于 Android 上隔离机器人的消息小组件"
date: 2026-11-12
categories: ["flaws"]
params:
  head: "Telegram 在漏洞报告后隔离机器人小组件"
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Telegram 新推出的小组件让机器人可以发送在用户设备上、于聊天中运行的小型程序。机器人能够发送小组件两天后，一个名为 V12 的账户发布视频，声称现在任何消息都能执行代码。随后，Telegram 公布的 Android 13.2.2 源代码把小组件引擎移入一个独立的隔离进程，并加上系统调用过滤器。安全公司 NebuSec 称，它用两种方法让代码绕过了这个过滤器，并在测试服务器上做了演示。"
  why: "机器人的小组件代码在手机本身上运行，因此其安全取决于 Telegram 的沙盒；目前在正式服务中，只有获批准的机器人可以发送小组件。"
  disputed: "Telegram 首席执行官帕维尔·杜罗夫写道，这个问题并不存在，没有人会仅因收到一条消息而被入侵，因为用户必须先启动第三方服务，而且即便如此也已在服务器端完全修复；他的帖子发布于 NebuSec 的说法之前。NebuSec 目前暂不公布这些漏洞的细节，也没有说明代码能触及什么。The Hacker News 发现，在公布的 13.2.2 源代码中，过滤器会阻止新进程，但对列出的其他调用只做记录。"
---

## 背景

2026 年 11 月，Telegram 推出了小组件（widget）：由机器人在聊天消息中发送的小型交互模块。Telegram 的文档称，小组件的 JavaScript 在用户设备上的小型 JavaScript 引擎 QuickJS 中运行，绝不在浏览器中运行，并处于没有网络访问权限的沙盒内；在正式服务中，小组件目前只能在与机器人的私聊中使用，其余功能在 Telegram 的测试服务器上运行。

## 事件经过

据 The Hacker News 报道，机器人在 11 月 17 日之前的一周开始可以发送小组件。两天后，一个名为 V12 的账户在 X 上发布视频，声称现在任何一条 Telegram 消息都可以被用来远程执行代码。Telegram 表示，第一次演示中的问题已经修复，修复已推送给所有用户。

2026 年 11 月 12 日，Telegram 公布了 Telegram for Android 13.2.2 (7303) 的源代码。在这一版本中，小组件引擎作为一个单独的服务在隔离进程中运行；应用清单中的一条注释写道：“无权限、无文件、无网络；每个小组件一个进程”。该引擎还加入了 seccomp 过滤器，可以拦截或记录该进程发出的系统调用。

11 月 13 日，Telegram 首席执行官帕维尔·杜罗夫就“所谓新 TG Android/Windows 小组件中的 RCE”发帖称：“这个问题并不存在。没有人仅仅因为收到一条消息就会被入侵。你必须先主动启动一个第三方服务。”他补充说，即便是这一点，也已在服务器端完全修补。

后来，安全公司 NebuSec 发布了一份技术分析，称其研究人员通过两种方式让代码在新过滤器之外运行：一种是利用过滤器未覆盖的一个小组件漏洞，另一种是把一个小组件漏洞与手机内核中的一个漏洞串联起来。在他们的视频中，一个机器人在 13.2.2 (7303) 上的小组件绕过了过滤器并打开了手机的计算器；他们是在 Telegram 的一台测试服务器上运行的，因为在正式服务中只有获得批准的机器人才能发送小组件。The Hacker News 于 11 月 17 日报道了此事。

## 受影响的人群

从机器人那里接收小组件的 Android 版 Telegram 用户（根据杜罗夫的帖子，还包括 Windows 应用的用户）。telegram-bot-api 项目的一名贡献者写道，目前普通机器人甚至在私聊中也不允许使用小组件；The Hacker News 没有找到后来表明这一限制已经解除的消息。

## 个人可以做什么

Telegram 首席执行官表示，该问题已在 Telegram 服务器上完全修补。据 The Hacker News 报道，卡巴斯基表示，它在人们访问某些 Telegram 频道时检测到疑似利用小组件漏洞的情况，其中有脚本下载了 WebRAT 恶意软件，并建议在修复发布之前不要运行小组件。它的警告既没有点名该漏洞，也没有说明受影响的版本。

## 存在争议或尚不清楚之处

杜罗夫说这个问题并不存在；他的帖子发布于 NebuSec 的演示之前。NebuSec 没有公开细节，没有给出任何 CVE 编号，没有说明是否已向 Telegram 报告这些漏洞，也没有说明除了打开计算器之外其代码还能做到什么，或者用户是否必须先启动机器人或点击小组件。The Hacker News 发现，在公布的 13.2.2 源代码中，过滤器被设为审计模式：它仍会阻止启动新的程序或进程，但对其他列出的调用只作记录并放行。公布的代码证实了这一点，其中的注释写着“暂时只审计”。人们实际安装的版本是否使用相同设置，尚无证据显示，也没有列出任何已修复的版本。卡巴斯基的报告没有把它看到的活动与这两次演示中的任何一次联系起来。

## 来源

- Telegram，[update to 13.2.2 (7303)](https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335)，GitHub 上的 Telegram-Android 代码库，2026 年 11 月 12 日。
- The Hacker News，[Researchers Claim Two RCE Exploits That Bypass Telegram's New Android Defenses](https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html)，2026 年 11 月 17 日。
- Pavel Durov，[他在 Telegram 频道上的帖子](https://t.me/s/durov/560)，2026 年 11 月 13 日。
- Telegram，[Telegram Widgets](https://core.telegram.org/bots/widgets)，2026 年 12 月 21 日查阅。
