---
title: "德国 BSI 通过恶意软件本身，向感染 Keenadu 的 Android 设备的用户弹窗示警"
date: 2026-12-16
categories: ["malware"]
params:
  head: "Keenadu：德国 BSI 向受感染的 Android 设备弹窗示警"
  source: "BSI"
  link: "https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html"
  source2: "BfDI"
  link2: "https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html"
  what: "德国联邦信息安全办公室（BSI）12 月 16 日表示，它首次直接在受感染设备上向用户发出警告。此次涉及的是 Keenadu，这是一种出厂预装的 Android 恶意软件，主要见于不太知名厂商的低价平板电脑，可下载其他恶意软件，用于广告欺诈、截获搜索请求以及完全访问设备。5 月，BSI 要求德国互联网服务提供商将该恶意软件的流量重定向到 BSI 自己的服务器，从而切断了攻击者的控制。BSI 通过这一渠道向该恶意软件发送指令，使其显示一则通知；BSI 表示该通知不会触及设备上的任何数据，并公开了通知的源代码。这项措施已征得联邦数据保护专员 BfDI 的同意。"
  why: "BSI 表示，其弹窗意味着设备已被感染；它还说，真正的弹窗不会要求点击链接、输入密码或银行信息，并可在 BSI 自己的网站上核实。弹窗本身不会清除恶意软件：Keenadu 位于固件中，因此病毒扫描或恢复出厂设置都不够，只有厂商提供的干净固件更新才能将其移除。在此之前，BSI 建议不要使用该设备，并在另一台设备上更改曾在其上使用的密码。"
  disputed: "未发现争议。BSI 没有给出受感染设备的数量，也没有点名任何厂商或型号。它表示不会读取设备上的任何数据，但会将这些设备的连接记录连同其 IP 地址保存最多三个月。"
---

## 背景

Keenadu 是卡巴斯基于 2026 年 2 月描述的一个后门。它在固件构建过程中被植入部分 Android 平板电脑的固件，因此在设备出售前就已存在，并让其运营者可以远程控制设备。德国联邦信息安全办公室（BSI）称，它是一种主要预装在不太知名厂商的低价平板电脑上的 Android 恶意软件，可以下载其他恶意软件，用于在线广告欺诈、截获搜索请求以及完全访问设备。

## 事件经过

2026 年 12 月 16 日，BSI 宣布首次直接在受感染设备上告知人们其设备感染了恶意软件。BSI 把受感染设备与攻击者控制服务器之间的流量重定向到自己的服务器上，这种技术称为“污水池”（sinkholing）。BSI 表示，攻击者因此已经失去了对该恶意软件的访问，也无法再通过这一途径加载更多恶意软件。BSI 会检测连接尝试，并把它们转交给相应的互联网服务提供商，以便后者通知自己的客户。

此外，从 2026 年 12 月 16 日起，受影响的设备上会出现一则通知。BSI 表示，显示这则通知不涉及对设备上数据的任何访问。据 teltarif 刊发的德新社（dpa）报道，这则通知是一条用德语和英语显示的红色警告消息。这项措施是在与联邦数据保护和信息自由专员（BfDI）协商一致的情况下、并在 Deutsche Telekom Security 的支持下实施的。

## 受影响的人群

流量经由德国互联网服务提供商到达 BSI 服务器的、感染了 Keenadu 的 Android 设备的用户，其中大多是使用不太知名厂商低价平板电脑的人。卡巴斯基在多个品牌的平板电脑固件中发现了 Keenadu，其中包括 Alldocube 的 iPlay 50 mini Pro，并统计到全球有 13,715 名用户遇到过 Keenadu 或其模块，大多数位于俄罗斯、日本、德国、巴西和荷兰。

## 个人可以做什么

BSI 表示，受影响的设备只有安装干净的固件更新才能清除感染，在此之前人们应停止使用该设备。它请看到通知的人到 BSI 自己的网站上了解后续步骤。德新社报道，BSI 强调，由于 Keenadu 位于固件中，病毒扫描或恢复出厂设置都不够。它列出的预防措施还包括：断开平板电脑的网络连接，不在上面输入任何密码或银行信息，向厂商询问是否有新的固件，以及在另一台可信设备上更改曾在该平板电脑上使用过的账户密码，特别是 Google 账户、电子邮件和银行账户。

卡巴斯基同样建议向厂商查询是否有固件更新，并在固件更换前停止使用该设备。它警告说，自行安装固件可能会使设备无法使用。

## 存在争议或尚不清楚之处

未发现争议。BSI 的公告没有给出德国受感染设备的数量，也没有点名任何厂商或型号。卡巴斯基认为，Keenadu 是通过供应链攻击进入固件的，因此厂商可能并不知道自己的设备已被感染。

## 来源

- BSI，[BSI informiert Betroffene über Schadsoftware-Infektionen](https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html)（德语），2026 年 12 月 16 日。
- BfDI，[关于 BSI 针对 Keenadu 所采取措施的简讯](https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html)（德语）。
- BSI，[Keenadu](https://www.bsi.bund.de/DE/Themen/Verbraucherinnen-und-Verbraucher/Cyber-Sicherheitslage/Methoden-der-Cyber-Kriminalitaet/Botnetze/Steckbriefe-aktueller-Botnetze/Steckbriefe/Keenadu/keenadu_node.html)，BSI 关于 Keenadu 僵尸网络及其提示的页面（德语），2026 年 12 月 21 日查阅。
- dpa，经 teltarif，[Tablet already infected at purchase: BSI warns with red popup](https://www.teltarif.de/en/bsi-keenadu-tablets-schadsoftware-android/news/108621.html)（自动英译），2026 年 12 月 16 日。
- Kaspersky Securelist，[Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/)，2026 年 2 月 17 日。
