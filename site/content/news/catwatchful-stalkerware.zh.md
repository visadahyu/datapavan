---
title: "跟踪软件 Catwatchful 暴露了 2.6 万名受害者手机上的数据"
date: 2025-07-02
categories: ["spyware", "flaws"]
params:
  source: "TechCrunch"
  link: "https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/"
  source2: "Eric Daigle (the researcher)"
  link2: "https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/"
  what: "一名研究人员发现了一个漏洞，它暴露了这款隐藏式 Android 应用约 6.2 万个客户登录信息；该应用会获取照片、消息、位置和实时音频。TechCrunch 报道称涉及约 2.6 万名受害者的手机数据，并称这是当年至少第五个发生数据外泄的间谍软件业务。"
  why: "这类应用隐藏在手机上，它们获取的私人数据还可能从卖家自己的服务器泄露。"
  disputed: "卖家将其宣传为儿童监护软件。运营者没有回复 TechCrunch。"
---

## 背景

跟踪软件（stalkerware）是能接触到手机实体的人安装在手机上的间谍软件，常被用来在未经同意的情况下监视配偶或伴侣。TechCrunch 指出，这类应用在各应用商店都被禁止，而这种未经同意的监控是违法的。Catwatchful 自称是儿童监护应用，但其官网曾宣称它“隐形”且“无法被检测到”。

## 事件经过

2025 年 6 月 9 日，加拿大安全研究员 Eric Daigle 在 Catwatchful 开设了一个免费试用账户，研究其服务的运作方式。受害者的照片、录音和其他数据存储在 Google 的 Firebase 中，而账户信息则经由运营者自己的另一个网页 API 传输。该 API 存在 SQL 注入漏洞。Daigle 借此读取了整张客户表：约 62,000 个 Catwatchful 账户的电子邮件地址和以明文存储的密码。他写道，这让人能够控制该服务的每一个账户。

他把这一发现交给了 TechCrunch。TechCrunch 看到了一份 6 月初的数据库副本，其中包含超过 62,000 名客户的电子邮件地址和密码，以及约 26,000 台受害者设备上的手机数据，部分记录可追溯到 2018 年。TechCrunch 于 2025 年 7 月 2 日发表报道，与 Daigle 的文章同日，并称 Catwatchful 至少是当年第五个泄露数据的间谍软件运营项目。

TechCrunch 在一台没有真实数据的虚拟 Android 设备上安装了该间谍软件，确认手机数据被上传到了该运营项目使用的一个 Firebase 实例。在 TechCrunch 把该恶意软件的副本提供给 Google 之后，Google 表示已在 Google Play Protect 中加入保护，现在它检测到 Catwatchful 或其安装程序时会向用户发出警告。被问及 Firebase 时，Google 于 6 月 25 日表示正在调查；截至报道发表时，数据仍托管在那里。托管该 API 的公司暂停了运营者的账户，使服务短暂中断，但服务随后在另一家托管商处恢复。Daigle 称，6 月 27 日有一个拦截 SQL 注入的过滤器被部署上线。TechCrunch 把一份数据库副本交给了数据泄露通知服务 Have I Been Pwned。

## 受影响的人群

该应用运行在 Android 上。TechCrunch 报道，大多数被入侵的设备依次位于墨西哥、哥伦比亚、印度、秘鲁、阿根廷、厄瓜多尔和玻利维亚。该间谍软件会获取受害者的照片、消息和实时位置，还能通过麦克风监听，并使用前置和后置摄像头。

## 个人可以做什么

TechCrunch 建议在采取行动前先制定安全计划，因为禁用间谍软件可能会惊动安装它的人，并推荐向 Coalition Against Stalkerware 寻求帮助。它报道说，即使 Catwatchful 处于隐藏状态，也可以在电话应用的拨号键盘上输入 543210 并按下拨号键来让它现形：如果已安装，该应用就会出现在屏幕上。TechCrunch 还附上了其查找和删除 Android 间谍软件的通用指南链接。Google Play Protect 现在会对 Catwatchful 及其安装程序发出警告。

## 存在争议或尚不清楚之处

销售方把该应用宣传为儿童监护软件。TechCrunch 认定的该服务运营者打开了 TechCrunch 的邮件，但没有回复；TechCrunch 也没有看到明确迹象表明客户会被告知这次数据泄露。

## 来源

- TechCrunch，[Data breach reveals Catwatchful 'stalkerware' is spying on thousands of phones](https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/)，2025 年 7 月 2 日。
- Eric Daigle，[Taking over 60k spyware user accounts with SQL injection](https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/)，2025 年 7 月 2 日。
