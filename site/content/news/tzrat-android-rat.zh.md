---
title: "ESET 发现 TZRat：冒充 Chrome、无需通常的同意即可投射屏幕的 Android 恶意软件"
date: 2026-12-01
categories: ["malware"]
params:
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET 于 2026 年 9 月和 10 月在罗马尼亚和阿联酋的手机上发现了冒充 Chrome 浏览器的恶意软件 TZRat。它借助无障碍服务打开“开发者选项”和“无线调试”，从屏幕上读取配对码，让手机与自身配对。之后它能以系统 shell 身份执行命令，并用 scrcpy 工具投射屏幕，不出现录屏提示或图标；它还会记录按键以及锁屏 PIN 码或图案。"
  why: "配对之后不会再出现任何权限请求。如果配对成功，手机的“无线调试”设置中会出现一台名为 tz-admin@android 的设备。"
  disputed: "TZRat 如何进入手机尚不清楚。ESET 在 Google Play 上没有发现它，并以中等置信度将其归于一个讲中文的团伙；其代码中的 Tianze Technology 名称属于一家真实公司，可能是被冒用。TZRat 的控制面板与 iOS 漏洞利用工具包 DarkSword 的控制面板曾托管在同一个 IP 地址上，但 ESET 表示没有找到两者有关联的确凿证据。"
---
