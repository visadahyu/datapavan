---
title: "Telegram 在一个其首席执行官否认存在的漏洞被报告之后，于 Android 上隔离机器人的消息小组件"
date: 2026-11-12
categories: ["flaws"]
params:
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Telegram 新推出的小组件让机器人可以发送在用户设备上、于聊天中运行的小型程序。机器人能够发送小组件两天后，一个名为 V12 的账户发布视频，声称现在任何消息都能执行代码。随后，Telegram 公布的 Android 13.2.2 源代码把小组件引擎移入一个独立的隔离进程，并加上系统调用过滤器。安全公司 NebuSec 称，它用两种方法让代码绕过了这个过滤器，并在测试服务器上做了演示。"
  why: "机器人的小组件代码在手机本身上运行，因此其安全取决于 Telegram 的沙盒；目前在正式服务中，只有获批准的机器人可以发送小组件。"
  disputed: "Telegram 首席执行官帕维尔·杜罗夫写道，这个问题并不存在，没有人会仅因收到一条消息而被入侵，因为用户必须先启动第三方服务，而且即便如此也已在服务器端完全修复；他的帖子发布于 NebuSec 的说法之前。NebuSec 目前暂不公布这些漏洞的细节，也没有说明代码能触及什么。The Hacker News 发现，在公布的 13.2.2 源代码中，过滤器会阻止新进程，但对列出的其他调用只做记录。"
---
