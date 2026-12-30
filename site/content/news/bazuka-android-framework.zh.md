---
title: "ThreatFabric 详述 Bazuka：一款躲在主屏幕截图后面的 Android 恶意软件"
date: 2026-11-18
categories: ["malware"]
params:
  head: "Bazuka：躲在主屏幕截图后面的 Android 恶意软件"
  source: "ThreatFabric"
  link: "https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html"
  what: "ThreatFabric 于 10 月底调查一款银行卡中继应用时发现了 Bazuka：一个植入程序、一个核心和 23 个模块，可记录按键、窃取锁屏 PIN 码或图案、读取短信和一次性验证码、替换剪贴板中的加密货币钱包地址，并中继非接触式银行卡数据。它借助无障碍服务关闭 Google Play 的保护组件，并开启“无线调试”以获取更多权限。它可以用主屏幕或锁屏的截图掩盖自己的操作。"
  why: "受害者先从下载页面安装一个应用，诱饵例如成人内容；恶意软件一旦获得无障碍服务，就会自行授予自己权限。"
  disputed: "ThreatFabric 没有指出被攻击的银行或国家，也没有给出受害者人数。其植入程序生成器中的设置旨在帮助应用通过 Google Play 的审核，ThreatFabric 认为这表明作者有意利用 Google Play，但没有看到这已发生的迹象。"
---

## 背景

荷兰移动安全公司 ThreatFabric 研究银行木马，也就是从手机窃取钱财或账户访问权限的恶意软件。其中一种日益增多的类型是 NFC 中继恶意软件，它通过手机读取受害者的非接触式银行卡，并把卡片数据中继给身处别处的犯罪分子。ThreatFabric 解释说，这类恶意软件的设计通常很简单：一个读卡应用、一个模拟银行卡的应用，以及两者之间的一台服务器。

## 事件经过

2026 年 11 月 18 日，ThreatFabric 发布了对 Bazuka 的分析。它是在 2026 年 10 月下旬调查一起涉及 NFC 中继应用的事件时发现 Bazuka 的。原本以为只是套在一个开源项目外面的简单外壳，结果却是一个完整的恶意软件框架：一个植入程序（dropper）或下载器、一个核心组件和 23 个模块。

在 ThreatFabric 能够追溯的样本中，植入程序的文件名表明以成人内容为诱饵，该公司称这一题材如今很常见。植入程序请求受害者允许安装来自其他来源的应用，然后安装下一阶段组件，由其加载核心组件和运营者所需的模块。负责招揽受害者的犯罪分子（称为 traffer）会以 IPTV 应用等为幌子搭建落地页。

核心组件向运营者的服务器报告设备详情并等待指令。它通过无障碍服务和 Android 的调试通道 ADB 给自己授予权限：它可以打开“设置”，开启“开发者选项”和“无线调试”，并获取配对码，以便自己连接到调试服务。它利用无障碍服务关闭 Google Play 的保护组件。它可以根据指令把主屏幕或锁定屏幕的截图覆盖在所有其他内容之上，ThreatFabric 称此前从未见过这种覆盖技术；它还能抵抗卸载并清除自己的数据。

这些模块包括：查找银行卡号、钱包地址和密码的键盘记录器；截获锁屏 PIN 码、密码或图案；读取、发送和删除短信并截取一次性验证码；替换剪贴板中的 BTC、ETH、TRC20 和 SOL 钱包地址；读取联系人；获取位置；获取照片、摄像头视频和麦克风音频；远程控制和屏幕直播；呼叫转移和 USSD 请求；一个让他人流量经由手机转发的代理；以及读取非接触式银行卡。运营者的控制面板代码无需登录即可访问，其中集成了 AI 语言模型，帮助运营者为受害者打分并管理感染。

## 受影响的人群

报告涉及的是 Android 手机。ThreatFabric 没有说明攻击针对哪些银行、哪些国家或多少人。它指出，核心组件会查找俄语、英语、中文和日语的屏幕元素，并且它已经看到首批在现实中使用该框架的尝试。

## 个人可以做什么

两个来源都没有给出面向用户的建议。报告显示，它追溯的那次感染始于一个从网站下载、不在 Google Play 上的应用，该应用请求了安装其他应用的权限；恶意软件随后设法获取无障碍服务；并且它会自行开启“开发者选项”和“无线调试”。

## 存在争议或尚不清楚之处

ThreatFabric 未能获得植入程序所安装的那一阶段组件。它在控制面板中发现了用最少权限构建植入程序的设置，以便应用更容易通过 Google Play 的审核；它认为这表明作者有意通过 Google Play 分发，但表示没有看到这已经发生的迹象。它没有点名任何受害者、银行或国家，也没有给出感染数量。

## 来源

- ThreatFabric，[Bazuka: The Fraud Framework That Can Do It All](https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all)，2026 年 11 月 18 日。
- The Hacker News，[Bazuka Android Malware Uses Fake Screen Overlays to Hide Credential Theft and Device Control](https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html)，2026 年 11 月 20 日。
