---
title: "在签名有效的 Android 平板固件中发现 Keenadu 后门"
date: 2026-02-17
categories: ["malware"]
params:
  source: "Kaspersky Securelist"
  link: "https://securelist.com/keenadu-android-backdoor/118913/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/"
  what: "卡巴斯基在 Alldocube 和其他未具名平板电脑的固件中发现了内置后门，涉及签名有效的固件映像和部分 OTA 更新。它可进行远程控制，主要用于广告欺诈。卡巴斯基统计到 13,715 名用户遇到过它或其模块。"
  why: "签名有效并不代表固件干净：研究人员认为这段代码是在固件构建过程中被加入的。"
  disputed: "Alldocube 此前承认某一型号存在恶意软件，后来发布了卡巴斯基认定干净的固件。Google 称受影响的 Play 应用已被移除，Play Protect 会拦截已知版本。"
---

## 背景

Android 固件，即设备出厂时自带的软件，由厂商签名，以便设备只接受正版更新。2025 年 4 月，卡巴斯基曾报告过隐藏在假冒 Android 设备固件中的 Triada 后门的一个版本。在寻找类似威胁时，其研究人员发现了一个新威胁，并将其命名为 Keenadu。

## 事件经过

2026 年 2 月 17 日，卡巴斯基的 Securelist 发布了分析报告。Keenadu 位于 Android 的核心库 libandroid_runtime.so 中，并从那里把自身的一个副本加载到设备上启动的每一个应用中。它是一个多阶段加载器，让运营者拥有不受限制的远程控制能力。在若干案例中，受感染的固件是以无线（OTA）更新的形式送达的。

在用户报告了可疑的网络请求之后，卡巴斯基确认 Alldocube 平板电脑的公开固件中存在该后门。在 iPlay 50 mini Pro 上，日期为 2023 年 8 月 18 日的固件以及它所检查的每一个后续版本都已被感染，包括 Alldocube 公开声明某款型号存在恶意软件之后发布的版本。所有映像都带有有效的数字签名。卡巴斯基推断，仅入侵更新服务器是不够的，因为攻击者还需要私有签名密钥；它的结论是，这段代码很可能是在构建固件时加入的，途径是一个以伪装成联发科（MediaTek）组件的名称放入固件源代码中的恶意库。它称之为供应链攻击，并表示厂商可能并不知情。

卡巴斯基获取的有效载荷会劫持浏览器中的搜索引擎，并把在 Chrome 地址栏中输入的搜索内容发送给攻击者，通过应用安装牟利，并暗中点击广告。Keenadu 还被发现内置于某些设备的系统应用中，包括一个人脸识别服务和一个启动器；也存在于其他应用中；还以点击模块的形式出现在 Google Play 上下载量超过 300,000 次的智能摄像头应用中。卡巴斯基发现 Keenadu 与 BADBOX 僵尸网络之间存在关联，BADBOX 曾下载 Keenadu 的加载器，但它认为两者是各自独立的僵尸网络。它还证实了 BADBOX、Triada 和 Vo1d 之间的关联，但表示这些关联本身并不能说明 Keenadu 与 Triada 直接相连。

## 受影响的人群

固件受感染的平板电脑的用户：卡巴斯基在 Alldocube 设备中发现了该后门，根据其数据，在其他厂商的平板电脑中也有发现；它已通知这些厂商，但没有点名。它统计到全球有 13,715 名用户遇到过 Keenadu 或其模块，大多数在俄罗斯、日本、德国、巴西和荷兰。有用户抱怨受感染的平板电脑上出现骚扰性广告和莫名其妙的声音。

## 个人可以做什么

卡巴斯基表示，无法用 Android 的常规工具删除受感染的库，否则设备将无法启动。它建议检查是否有固件更新，因为干净的版本可能已经推出，然后用可靠的安全产品检查设备；如果厂商没有提供干净的固件，可以自行安装，但要知道这可能导致设备无法使用；在固件更换前停止使用设备。如果某个系统应用受到感染，它建议改用替代应用，或避免使用该功能。用户自行安装的受感染应用可以直接卸载。

## 存在争议或尚不清楚之处

Alldocube 此前曾承认其一款平板电脑型号存在恶意软件，但没有说明是哪种恶意软件以及如何发生的。它后来发布了新固件并请卡巴斯基检查，卡巴斯基确认这些版本未受感染。卡巴斯基向 Google 通报了 Play 上受感染的应用，Google 移除了这些恶意软件。卡巴斯基表示，Keenadu 目前主要用于广告欺诈，但不排除日后会被用来窃取登录凭据。其他受影响厂商的名称尚不清楚。

## 来源

- Kaspersky Securelist，[Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/)，2026 年 2 月 17 日。
- BleepingComputer，[关于 Android 固件和 Google Play 应用中的 Keenadu 后门的报道](https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/)，2026 年 2 月。
