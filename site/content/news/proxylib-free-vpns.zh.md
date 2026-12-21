---
title: "Google Play 上的免费 VPN 应用暗中把手机变成代理"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "HUMAN 的研究人员列出了 28 款 Google Play 应用（其中 17 款是免费 VPN），它们通过一个隐藏的代码库 PROXYLIB 把 Android 设备变成代理节点；LumiApps 后来还把这个代码库作为变现 SDK 向应用开发者提供。Google 移除了全部 28 款，并称 Play Protect 会停用它们。"
  why: "免费 VPN 可能用您的连接传输别人的流量，而迹象可能只是网速变慢或网站被屏蔽。"
  disputed: "与代理销售商 Asocks 的关联是 HUMAN 自己的评估，目前尚不清楚这些应用的开发者知情到什么程度。"
---

## 背景

住宅代理网络出售普通人网络连接的使用权，让其客户的流量看起来来自家庭地址。安全公司 HUMAN 指出，犯罪分子利用这类网络来掩盖密码喷洒、广告欺诈和撞库攻击，其中一些网络是通过在人们不知情安装的应用中植入隐藏代码搭建起来的。

## 事件经过

2023 年 5 月，测量公司 IAS 的研究人员发现，免费 VPN 应用 Oko VPN 会把运行它的手机变成代理节点；Google 将其从 Google Play 下架。在此基础上，HUMAN 的 Satori 团队又在 Google Play 上发现了 28 款带有同一隐藏代码库的应用，并将该库命名为 PROXYLIB，于 2024 年 3 月 26 日公布了调查结果。Malwarebytes 报道，这 28 款中有 17 款是免费 VPN。

这些应用中的任何一款一旦启动，就会在一台控制服务器上注册手机，并打开一个持久连接，在用户不知情的情况下通过它转发他人的网络流量。这段代码会随手机重启而重新运行，并以前台服务的形式运行，以保持存活。

从 2023 年 5 月下旬起，HUMAN 看到 LumiApps 把一个更新的版本作为“变现”SDK 对外提供，并且使用同一套服务器基础设施。应用开发者可以把它嵌入自己的应用，任何人也都可以上传某个应用的安装文件，在没有源代码的情况下让对方把 SDK 加进去。HUMAN 在第三方应用库中发现了数百款含有它的应用，大多是知名应用的修改版，还发现有几名开发者把它放进了 Google Play 上的应用。HUMAN 还发现了把 PROXYLIB 与出售住宅代理的公司 Asocks 联系起来的证据：它看到发往 Asocks 的请求经由它自己那部受感染的测试手机发出。

在 HUMAN 的研究之后，Google 从 Google Play 下架了这 28 款应用。HUMAN 表示，在装有 Google Play 服务的 Android 设备上默认开启的 Google Play Protect 现在能保护用户免受 PROXYLIB 侵害，即使这类应用来自 Google Play 之外，它也能发出警告或加以拦截。

## 受影响的人群

从 Google Play 安装了这 28 款应用之一（其中大多是免费 VPN）的 Android 用户，或从第三方网站安装了带有 LumiApps SDK 的修改版应用之一的用户。HUMAN 的包名列表包括 com.okovpn.app、com.yellowflashvpn、com.fastflyvpn 和 com.turbotunnelvpn 等应用。HUMAN 发现，Oko VPN 的 iOS 版本并无恶意。

## 个人可以做什么

Malwarebytes 建议卸载在下架前安装的任何一款所列应用，不要从第三方网站安装应用，也不要安装免费 VPN。它指出，受影响的人可能会发现网速变慢，因为他们的带宽被他人占用，而且他们的 IP 地址可能会在某个时候被网站封禁。HUMAN 提到了在装有 Google Play 服务的设备上默认开启的 Google Play Protect。

## 存在争议或尚不清楚之处

与 Asocks 的关联是 HUMAN 的评估：它表示相信运营者是通过 Asocks 出售访问权限的。HUMAN 指出，Asocks 的网站没有提供任何关于其住宅代理如何获得的信息。每款应用的开发者知情到什么程度尚不清楚：LumiApps 的服务允许任何人把 SDK 加入现有应用。HUMAN 的报告没有说明有多少部手机被纳入其中。

## 来源

- BleepingComputer，[关于把手机变成代理的 Google Play 免费 VPN 应用的报道](https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/)，2024 年 3 月。
- Malwarebytes，[Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies)，2024 年 4 月 1 日。
- HUMAN Satori Threat Intelligence，[PROXYLIB and LumiApps Transform Mobile Devices into Proxy Nodes](https://www.humansecurity.com/learn/blog/satori-threat-intelligence-alert-proxylib-and-lumiapps-transform-mobile-devices-into-proxy-nodes/)，2024 年 3 月 26 日。
