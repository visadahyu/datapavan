---
title: "卡巴斯基称，一款假冒的 Android VPN 应用可完全控制未安装 11 月修复的手机"
date: 2026-12-30
categories: ["malware", "vpns", "flaws"]
params:
  head: "假冒 VPN 应用可控制 Android 手机，卡巴斯基称"
  source: "Kaspersky"
  link: "https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android"
  source2: "Android Security Bulletin"
  link2: "https://source.android.com/docs/security/bulletin/2026/2026-11-01"
  what: "卡巴斯基于 12 月 30 日报告称，一些搜索 VPN 应用的人从钓鱼页面下载了一款假冒应用，形式是 APK 文件。据该公司介绍，攻击者可借助这款应用取得加密货币钱包的私钥、查看屏幕、使用摄像头和麦克风、读取短信，并获取已安装应用的列表。Google 在 11 月修复了一个漏洞；在该漏洞仍未修复的设备上，攻击者可能取得 root 权限，也就是最高级别的控制权。卡巴斯基没有说明应用的名称，也没有说明有多少设备中招。"
  why: "有了 root 权限，攻击者不需要机主点按或批准任何东西，就能向设备下达命令。这个漏洞（CVE-2026-43284）在安全补丁级别为 2026 年 11 月 5 日或更新的 Android 设备上已经修复。但这并不意味着该应用在已更新的手机上就无害：卡巴斯基说，攻击者还可以在机主打开的任何应用上覆盖一个假的登录页面，以骗取密码。"
  disputed: "这份报告仅来自卡巴斯基一家，而它销售针对此类应用的防护产品。报告没有说明在哪些国家发现了这款应用、是否有钱被盗，也没有说明幕后是谁。ESET 曾于 12 月 17 日介绍另一款利用同一漏洞的 Android 应用 GhostBroker；两家公司都没有把两者联系起来。"
---

## 背景

APK 是 Android 用来安装应用的文件。从网站下载 APK 的人，得不到应用商店的检查。

获取手机的 root 权限，就是取得对整个系统的控制，越过把一个应用与其他应用的数据隔开的屏障。Google 把这里利用的漏洞列为高严重性，它位于 Android 内核中负责网络的部分。

## 事件经过

2026 年 12 月 30 日，卡巴斯基发布了一则简短的警告，并附上部分钓鱼页面的图片，页面使用英语和西班牙语。人们是在搜索 VPN 应用时进入这些页面的。

卡巴斯基说，在没有安装修复的设备上，攻击者可能利用该漏洞取得 root 权限，然后使用 Android 的命令行，即一种接收文字命令的工具。有了加密货币钱包的私钥，他们就可能把里面的钱转走。

**另一款应用中的同一漏洞**。ESET 于 12 月 17 日介绍的 GhostBroker 来自一个虚假投资网站，它同时利用了这个漏洞和另一个漏洞。卡巴斯基介绍的应用则伪装成 VPN，而且卡巴斯基只提到这一个漏洞。两家公司都没有说这两款应用有关联。

## 受影响的人群

从这些页面安装了 VPN 应用的人，不论使用哪种 Android 设备。漏洞仍未修复的设备，就有可能被取得 root 权限。VPNCompare 指出，安全更新到达各款手机的时间不同，较旧的机型可能根本收不到。

## 个人可以做什么

- 查看安全补丁级别。在许多手机上，它位于“设置”“关于本机”“Android 版本”中的“Android 安全更新”一栏；名称因制造商而异。2026 年 11 月 5 日或更新的级别包含这项修复。仅有 11 月 1 日的级别并不能保证包含它。
- 卡巴斯基建议，只从可信来源安装应用，不要点按自己没有把握的链接。对于 VPN，VPNCompare 说得更具体：从 Google Play，或从提供商自己网站上的链接获取，并仔细核对网址，而不是点击搜索结果中的第一个下载按钮。
- 在 Google Play 被封锁的地方，剩下的就是提供商自己的网站。如果连它也被封锁该怎么办，两个来源都没有说明。通过搜索找到的下载页面不能代替它：这款假冒应用正是这样到达用户手中的。
- VPNCompare 建议，最近从陌生网站安装过 VPN 的人应将其移除，并运行一次安全扫描。如果有迹象表明手机已被他人控制，它认为恢复出厂设置是更稳妥的选择。
- 它还建议，把加密货币钱包中的资金转移到在另一台设备上新建的钱包，并同样用另一台设备更改重要密码。

## 存在争议或尚不清楚之处

卡巴斯基的文章没有给出这款应用出现时所用的名称，因此读者无法按名称在手机上查找。文章也没有说明该应用是否曾在商店上架、是否真能作为 VPN 使用，以及移除它是否足以终止攻击。

漏洞本身没有疑问：它列在 Google 的公告中，ESET 也发现 GhostBroker 利用了它。上文的建议来自 VPNCompare；该网站推荐 VPN，并说明可能从站内链接中赚取佣金。

## 来源

- Kaspersky，[Kaspersky finds a backdoor in a fake VPN app for Android](https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android)，2026 年 12 月 30 日。
- Android Open Source Project，[Android Security Bulletin, November 2026](https://source.android.com/docs/security/bulletin/2026/2026-11-01)，2026 年 11 月 2 日，2026 年 12 月 22 日更新。
- VPNCompare，[Fake Android VPN App Can Take Over Phones and Steal Crypto Keys, Kaspersky Warns](https://www.vpncompare.co.uk/fake-android-vpn-app-kaspersky-warning/)，2026 年 12 月 31 日。
- ESET，[Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/)，2026 年 12 月 17 日。
- Google，[Check & update your Android version](https://support.google.com/android/answer/7680439)，2027 年 1 月 1 日查阅。
