---
title: "ESET 发现 TZRat：冒充 Chrome、无需通常的同意即可投射屏幕的 Android 恶意软件"
date: 2026-12-01
categories: ["malware"]
params:
  head: "TZRat：冒充 Chrome 并投射屏幕的 Android 恶意软件"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET 于 2026 年 9 月和 10 月在罗马尼亚和阿联酋的手机上发现了冒充 Chrome 浏览器的恶意软件 TZRat。它借助无障碍服务打开“开发者选项”和“无线调试”，从屏幕上读取配对码，让手机与自身配对。之后它能以系统 shell 身份执行命令，并用 scrcpy 工具投射屏幕，不出现录屏提示或图标；它还会记录按键以及锁屏 PIN 码或图案。"
  why: "配对之后不会再出现任何权限请求。如果配对成功，手机的“无线调试”设置中会出现一台名为 tz-admin@android 的设备。"
  disputed: "TZRat 如何进入手机尚不清楚。ESET 在 Google Play 上没有发现它，并以中等置信度将其归于一个讲中文的团伙；其代码中的 Tianze Technology 名称属于一家真实公司，可能是被冒用。TZRat 的控制面板与 iOS 漏洞利用工具包 DarkSword 的控制面板曾托管在同一个 IP 地址上，但 ESET 表示没有找到两者有关联的确凿证据。"
---

## 背景

Android 调试桥（ADB）是一种开发者工具，用于从电脑控制手机：安装应用、运行命令行外壳命令等。自 Android 11 起，它可以通过 WLAN 工作，但前提是先完成一次本应需要真人操作的配对：进入好几层菜单，批准一个提示，并在电脑上输入手机上显示的六位数代码。另外，Android 通常只有在用户在对话框中同意后，才允许应用录制屏幕，之后还会显示录制图标。

## 事件经过

2026 年 12 月 1 日，ESET 发布了对 TZRat 的分析，这是一种为窃取财务信息而打造的远程访问木马。ESET 于 2026 年 9 月 22 日首次收到它，并在罗马尼亚（9 月 26 日和 10 月 3 日）和阿联酋（9 月 27 日）的设备上看到了另一个变种。它伪装成 Chrome 浏览器。

TZRat 被打开后，会要求用户为它开启无障碍服务。一旦获准，它就用一张伪造的 Chrome 加载画面遮住屏幕，并在画面底下自行操作设置：点按“版本号”七次以解锁“开发者选项”，开启“无线调试”并接受确认，打开配对界面，读取六位数代码，并利用其自带的配对库让手机与自己配对。为此，它带有一个包含 38 种语言的短语表，并覆盖 12 个版本的 Android 界面。

配对完成后，它无需再经过任何权限提示，就可以运行命令行外壳命令、点按屏幕、授予自己更改受保护设置的权利，以便重新开启自己的无障碍访问权限，并让 ADB 在一个固定端口上保持监听，再把该端口中继给其运营者。它通过这条通道运行开源屏幕镜像工具 scrcpy，在没有通常的同意对话框或录制图标的情况下实时直播屏幕。它接受 100 多条命令，包括拍照、录制麦克风、追踪位置、记录按键，以及截获锁屏 PIN 码或图案。它会收集在应用中输入的密码，并能显示钓鱼页面。它通过获取设备管理员权限、利用无障碍服务取消卸载操作来抵抗删除，还会播放无声的声音，让 Android 保持其运行。

## 受影响的人群

用户安装了这个伪造的 Chrome 应用并为其开启了无障碍服务的 Android 手机。ESET 在罗马尼亚和阿联酋发现了它；ESET 表示，鉴于它覆盖的语言和界面版本范围之广，没有哪个国家或主要品牌不在其攻击范围之内。

## 个人可以做什么

ESET 表示，TZRat 从未出现在 Google Play 上，而在装有 Google Play 服务的 Android 设备上默认开启的 Google Play Protect 可以防范已知版本。如果配对已经成功，“设置”中的“开发者选项”>“无线调试”>“已配对的设备”下会出现一个名为 tz-admin@android 的设备。The Hacker News 指出，由于没有证据表明 TZRat 曾出现在 Google Play 上，用户是被诱骗从其他渠道安装它的，例如通过短信钓鱼、恶意广告或社会工程；它还指出，该恶意软件的确切传播方式尚不清楚。

## 存在争议或尚不清楚之处

ESET 尚未查明 TZRat 是如何传播的。由于代码和管理面板中有中文字符串，它以中等置信度将 TZRat 归于一个使用中文的团体。代码提到了“Tianze Technology”，这是一家真实存在、但似乎并不销售 Android 应用的公司；ESET 表示，运营者可能借用了它的名字。2026 年年中，TZRat 的管理面板与 DarkSword（一条被多个团体使用的 iOS 漏洞利用链）的一个管理面板托管在同一个 IP 地址的不同端口上，但 ESET 没有找到二者存在关联的确凿证据。ESET 认为服务器可能利用 AI 引导恶意软件通过陌生界面，但没有这方面的证据。

## 来源

- ESET，[Silent takeover: New Android malware secretly streams screens](https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/)，2026 年 12 月 1 日。
- The Hacker News，[New TZRat Android Malware Silently Hijacks Phones and Streams Victims' Screens](https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html)，2026 年 12 月 2 日。
