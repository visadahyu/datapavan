---
title: "手机厂商的平台签名密钥被发现用于为 Android 恶意软件签名"
date: 2022-12-01
categories: ["malware", "flaws"]
params:
  source: "BleepingComputer (on Google's Android partner report)"
  link: "https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/"
  source2: "The Register"
  link2: "https://www.theregister.com/2022/12/05/compromised_android_keys/"
  what: "Google 的 Android 安全团队列出了 10 个用泄露的平台密钥签名的恶意软件样本；这类密钥可以让应用获得系统级访问权限。已查明的密钥中包括三星、LG、Revoview 和联发科的密钥；另一些密钥的所有者未被查明。"
  why: "用这类密钥签名的应用可以请求与系统相同的特权，并能广泛访问手机上的数据。"
  disputed: "Google 表示手机厂商已采取行动保护用户，并称未在 Google Play 上发现这些恶意软件的迹象。当时的报道称，部分泄露的密钥仍在被用于为应用签名。"
---

## 背景

每家 Android 手机厂商都用自己的一把密钥，也就是平台证书，为其系统核心签名。Google 的警报解释说，这个证书为系统映像中的“android”应用签名，该应用以一个权限极高的用户 ID android.uid.system 运行，并拥有系统权限，其中包括访问用户数据的权限。任何用同一证书签名的其他应用都可以请求以同一 ID 运行，从而获得同样的访问级别。BleepingComputer 补充说，这类权限包括管理正在进行的通话、安装或删除应用，以及收集设备信息。

## 事件经过

Google Android 安全团队的逆向工程师 Łukasz Siewierski 发现了一些用多家 Android 设备厂商的平台证书签名的恶意软件。他的报告提交在 Android Partner Vulnerability Initiative 的问题跟踪系统中，并在 2022 年 12 月 1 日前公开，其中列出了十个恶意软件样本及其 SHA-256 哈希值和签名所用的证书。

BleepingComputer 在 VirusTotal 上搜索这些哈希值后发现，其中一些证书属于 Samsung Electronics、LG Electronics、Revoview 和 MediaTek。其余证书的所有者无法确定。VirusTotal 上的安全公司将这些样本识别为展示广告的木马、信息窃取程序、Metasploit 以及可以安装更多恶意软件的植入程序（dropper）。BleepingComputer 公布了这十个样本的包名。

Google 的报告要求每家受影响的厂商用一组新密钥替换该证书，调查证书是如何泄露的，并尽量少用平台证书为应用签名，以便日后若再发生此类情况，替换成本更低。

## 受影响的人群

该报告涉及的是厂商平台证书在这十个之列的 Android 设备。来源没有说明涉及哪些设备型号、多少部手机，也没有说明这些样本是在哪里发现的：应用商店、第三方网站，还是定向攻击中。Google 对这两家媒体表示，没有迹象表明该恶意软件现在或曾经出现在 Google Play 上。

## 个人可以做什么

Google 建议用户确认自己运行的是最新版本的 Android。它表示，手机厂商已为用户采取了保护措施，它用来扫描系统映像的 Build Test Suite 能检测出被泄露的密钥，Google Play Protect 也能检测出该恶意软件。The Register 援引 Mishaal Rahman 的话警告说，如果某厂商的平台证书已经泄露，就无法确信一个应用真的来自该厂商，并建议不要从第三方网站、在 Google Play 或厂商自己的可信商店之外安装此类应用。

## 存在争议或尚不清楚之处

这些证书是如何被用来为恶意软件签名的，目前尚不清楚：BleepingComputer 写道，没有信息表明是攻击者窃取了证书，还是有授权访问权限的人为这些应用签了名。Google 表示，所有受影响方都已获通知，并已采取措施减轻对用户的影响。但 BleepingComputer 发现，至少三星泄露的那张证书仍在用于为应用签名；The Register 报道，截至 12 月 1 日，一些泄露的证书仍在用于签名。

## 来源

- BleepingComputer，[Samsung, LG, Mediatek certificates compromised to sign Android malware](https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/)，2022 年 12 月 1 日。
- The Register，[Google warns stolen Android keys used to sign info-stealing malware](https://www.theregister.com/2022/12/05/compromised_android_keys/)，2022 年 12 月 5 日。
