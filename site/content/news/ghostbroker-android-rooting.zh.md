---
title: "GhostBroker：来自虚假投资网站的 Android 恶意软件，可不经询问获取手机的 root 权限"
date: 2026-12-17
categories: ["malware", "flaws"]
params:
  head: "GhostBroker：可获取 root 权限的 Android 恶意软件"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html"
  what: "ESET 于 12 月 17 日报告称，被它认定为欺诈的在线投资平台 AuroraEx 正在分发一款名为 GhostBroker 的 Android 应用，该应用一被打开就试图完全控制手机。它带有 133 套针对不同手机和系统版本的攻击配置，并利用 Android 核心（Linux 内核）中的两个已知漏洞。攻击一旦成功，它便不经询问开启所需的权限，把屏幕实时传给其运营者，并让他们点按和输入文字。同一网站还提供 iPhone 恶意软件 DarkSwordBroker，它伪装成名为 AuraTunnel 的免费 VPN，目标是加密货币钱包数据和 iPhone 的密码存储。"
  why: "在攻击得手的手机上，Android 通常的同意提示不会出现：打开应用后，用户看到的只是一个投资网站。安全补丁级别为 2026 年 11 月 5 日或更新的 Android 手机已修复这两个漏洞。ESET 称，GhostBroker 从未出现在 Google Play 上，而在装有 Google Play 服务的手机上默认开启的 Play Protect 会拦截它已知的版本。"
  disputed: "ESET 未能确定有多少人中招、分布在哪里；鉴于检测到的数量很少，且注册需凭邀请，它认为这场活动可能具有较强的针对性。The Hacker News 称，是否有手机真的被成功控制尚不清楚。ESET 没有在已修复和未修复的 iOS 版本上测试针对 iPhone 的攻击。两个来源都没有 AuroraEx 的回应。"
---

## 背景

Android 把每个应用放在各自封闭的空间里，与其他应用的数据隔开。获取手机的 root 权限，就是取得对整个系统的管理员权限，这道屏障也就随之消失。

在被称为“杀猪盘”的骗局中，受害者被说服把钱投入虚假的投资平台，看到的是虚构的收益，随后才发现无法提现。ESET 认为 AuroraEx 就是这样的骗局。该平台至少从 2025 年 5 月起就在运营；2025 年 10 月，经纪商评测网站 BrokersView 得出结论，认为它看起来是骗局。

## 事件经过

据 ESET 介绍，2026 年 10 月，该平台的运营者告诉用户平台遭到黑客攻击，暂停了提现，并宣布将推出移动应用作为补救。10 月 29 日，他们在自己的网站上提供该应用，次日又称网页版将关闭。ESET 认为，这些说法很可能是诱使人们安装恶意软件的借口。ESET 于 11 月 2 日发现了这款 Android 应用，并于 2026 年 12 月 17 日发布了分析。

GhostBroker 一边显示投资网站，一边在后台攻击手机。它利用两个漏洞，分别被称为 GhostLock（CVE-2026-43499）和 Dirty Frag（CVE-2026-43284）。一旦取得 root 权限，它会：

- 开启自己的无障碍服务，该服务可以读取屏幕并输入文字；
- 把自己设为设备管理员，使自己更难被卸载；
- 自行允许截取屏幕，并用正规的屏幕镜像工具 scrcpy 实时传送画面，而不出现通常的同意提示或指示标志；
- 通过开源项目 vitRemote 的一个修改版，接收运营者的点按、滑动和文字输入。

ESET 警告说，运营者可能借此获得密码、PIN 码和一次性验证码，并从银行和钱包应用中转走资金。手机重新启动后，root 权限会丢失，但只要应用仍在手机上，它就可以再次攻击。强行停止该应用不一定能终止画面传送。

iPhone 应用确实能作为 VPN 使用，但它还试图收集钥匙串（iOS 存放已存密码的地方），以及苹果备忘录和 150 多款加密货币钱包应用的数据。

## 受影响的人群

GhostBroker 的攻击配置涵盖三星、Google、vivo 与 iQOO、OPPO、小米、Redmi 和一加的机型，其中包括一些近期的旗舰机型。能否成功取决于机型、固件、内核版本以及漏洞是否已修复。iPhone 恶意软件在编写时设定为：在 17 版中的 iOS 17.8 或更高版本、18 版中的 18.7.2 或更高版本，以及 26 版中的 26.6.2 或更高版本上，跳过其主要的数据收集。中文元素让 ESET 认为，讲中文的人可能是主要目标之一。

## 个人可以做什么

ESET 建议谨慎对待投资邀约，不要安装来源不可信的应用，并安装最新的安全更新。在 Android 上，请查看手机是否可以更新到 2026 年 11 月 5 日或更新的补丁级别。

要移除 GhostBroker，ESET 给出的顺序如下：

1. 在手机的安全设置中找到设备管理应用列表，停用 AURORAEX。
2. 在无障碍设置中，关闭名为 vitRemote remote control 的服务。
3. 卸载该应用并重新启动手机。

在 iPhone 上，请删除 AuraTunnel 应用，移除随它安装的任何开发者描述文件，并更新 iOS。

移除并不能挽回已经发生的盗窃。ESET 建议用可信的设备更改密码、使用两步登录、检查账户交易，并把加密货币转移到新建的钱包中。

## 存在争议或尚不清楚之处

受害者的人数和所在国家尚不清楚。ESET 以中等置信度判断 GhostBroker 的分发始于 2026 年 10 月底。它认为，由于网站没有给出任何说明，iPhone 用户可能是由平台客服一步步指导安装的。攻击代码似乎来自公开项目；ESET 没有证据表明这些项目的开发者参与其中。

## 来源

- ESET，[Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/)，2026 年 12 月 17 日。
- The Hacker News，[Investment Scam Spreads Android Rooting and iOS Malware Targeting 150+ Crypto Wallet Apps](https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html)，2026 年 12 月 21 日。
