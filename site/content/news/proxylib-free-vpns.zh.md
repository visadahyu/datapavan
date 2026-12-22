---
title: "Google Play 上的免费 VPN 应用暗中把手机变成代理"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "HUMAN 的研究人员列出了 28 款 Google Play 应用（其中 17 款是免费 VPN），它们通过一个隐藏的代码库 PROXYLIB 把 Android 设备变成代理节点；一个名为 LumiApps 的 SDK 也能加载这个代码库。这些应用已从 Google Play 下架，Malwarebytes 称 Play Protect 现在能保护用户免受 PROXYLIB 侵害。"
  why: "免费 VPN 可能用您的连接传输别人的流量，而迹象可能只是网速变慢或网站被屏蔽。"
  disputed: "与代理销售商 Asocks 的关联是 HUMAN 自己的评估，目前尚不清楚这些应用的开发者知情到什么程度。"
---

## 背景

住宅代理网络出售普通人网络连接的使用权，让其客户的流量看起来来自家庭地址。Malwarebytes 指出，犯罪分子利用这类网络进行广告欺诈、密码喷洒和撞库攻击。The Hacker News 补充说，其中一些网络是通过诱骗人们安装会让其设备成为网络一部分的应用搭建起来的。

## 事件经过

安全公司 HUMAN 的 Satori 团队在 Google Play 上发现了 28 款带有一个隐藏代码库的应用，并将该库命名为 PROXYLIB，它会把运行这些应用的手机变成代理节点。Malwarebytes 报道，这 28 款中有 17 款是免费 VPN。

据 The Hacker News 报道，这些应用会联系一台远程服务器，把手机纳入代理网络，并在用户不知情的情况下处理来自该网络的请求。

HUMAN 还发现了一个名为 LumiApps 的 SDK，可用来加载 PROXYLIB。应用开发者可以把它嵌入自己的应用；The Hacker News 报道，LumiApps 还允许任何人上传某个应用（甚至是正规应用）的安装文件，让其把 SDK 加进去。据 Malwarebytes 报道，HUMAN 在第三方应用库中发现了数百款似乎使用了 LumiApps 的应用。据 Malwarebytes 报道，HUMAN 还把 PROXYLIB 与出售代理节点访问权的公司 Asocks 联系了起来。

在 HUMAN 的研究之后，这 28 款应用已从 Google Play 下架。Malwarebytes 表示，在装有 Google Play 服务的 Android 设备上默认开启的 Google Play Protect 现在能自动保护用户免受 PROXYLIB 侵害。

## 受影响的人群

从 Google Play 安装了这 28 款应用之一（其中大多是免费 VPN）的 Android 用户，或从第三方网站安装了带有 LumiApps SDK 的修改版应用之一的用户。

## 个人可以做什么

Malwarebytes 建议卸载在下架前安装的任何一款所列应用，不要从第三方网站安装应用，也不要安装免费 VPN。它指出，受影响的人可能会发现网速变慢，因为他们的带宽被他人占用，而且他们的 IP 地址可能会在某个时候被网站封禁。

## 存在争议或尚不清楚之处

与 Asocks 的关联是 HUMAN 的评估，它对 Help Net Security 表示对此有高度把握。它还指出，Asocks 的网站没有提供任何关于其住宅代理如何获得的信息。每款应用的开发者知情到什么程度尚不清楚：HUMAN 称，开发者可能在使用 LumiApps 时并不知道它在后台做什么。各来源都没有说明有多少部手机被纳入其中，而 The Hacker News 统计的是 29 款应用，不是 28 款。

## 来源

- Help Net Security，[Apps secretly turning devices into proxy network nodes removed from Google Play](https://www.helpnetsecurity.com/2024/03/26/smartphone-apps-proxy-network/)，2024 年 3 月 26 日。
- Malwarebytes，[Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies)，2024 年 4 月 1 日。
- The Hacker News，[Malicious Apps Caught Secretly Turning Android Phones into Proxies for Cybercriminals](https://thehackernews.com/2024/04/malicious-apps-caught-secretly-turning.html)，2024 年 4 月 1 日。
