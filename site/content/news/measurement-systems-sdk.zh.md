---
title: "Google 移除带有数据收集 SDK 的应用，估计涉及 6000 万台设备"
date: 2022-04-06
categories: ["data"]
params:
  source: "SiliconANGLE (on the AppCensus findings)"
  link: "https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/"
  source2: "Bitdefender"
  link2: "https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies"
  what: "AppCensus 的研究人员在 Google Play 应用中发现了巴拿马公司 Measurement Systems 的一个 SDK，它会获取电话号码、电子邮件地址和 GPS 数据，并能读取剪贴板。据估计，带有该 SDK 的应用安装在至少 6000 万台设备上。Google 在 2022 年 3 月移除了数十款此类应用。"
  why: "包括祈祷和测速提醒应用在内的普通应用都带有这段代码，其制作方向开发者付费以加入这段代码。"
  disputed: "有报道通过公司记录和网站注册信息，将该公司与一家美国国防承包商联系起来。Measurement Systems 称此说法不实，并否认存在任何此类联系。"
---

## 背景

许多应用都包含软件开发工具包（SDK），即其他公司提供的、用于增加功能或带来收入的代码。有些 SDK 厂商付钱让应用开发者嵌入它们的代码，然后从这些应用的用户那里收集数据。用户通常看不到一个应用里含有哪些 SDK。

## 事件经过

国际计算机科学研究所（International Computer Science Institute）和加州大学伯克利分校的 Serge Egelman，以及卡尔加里大学的 Joel Reardon，经营着应用分析公司 AppCensus。他们在 Google Play 上的 Android 应用中发现了一个 SDK，它为总部位于巴拿马的 Measurement Systems S. de R.L. 收集用户数据。他们通知了 Google、美国隐私监管机构以及《华尔街日报》，后者于 2022 年 4 月 6 日报道了这些发现。

根据 SiliconANGLE 对相关报道的概述，该 SDK 会收集电话号码、电子邮件地址、GPS 位置和手机标识符。它还能在用户复制粘贴时收集剪贴板中的内容（例如密码），并扫描手机存储的部分区域，包括 WhatsApp 下载文件夹中的文件。Bitdefender 援引 AppCensus 的说法，补充提到了 IMEI 码和 WLAN 网络名称，并指出不同的应用带有不同实现的 SDK，因此收集的数据因应用而异。《华尔街日报》报道，Measurement Systems 付钱给世界各地的开发者让他们嵌入该 SDK，并告诉他们它特别想要来自中东、中欧和东欧以及亚洲的数据。

Reardon 写道，一个把人们真实的电子邮件地址和电话号码与其精确位置历史关联起来的数据库，可以被用来根据某人的电话号码或电子邮件查出其行踪，并用来针对记者、异见人士或政治对手。

在研究人员报告之后，Google 于 2022 年 3 月 25 日把带有该 SDK 的应用从 Google Play 下架。一位 Google 发言人表示，如果移除该 SDK，这些应用可以重新上架。

## 受影响的人群

带有该 SDK 的 Android 应用的用户。其中包括几款下载量超过 1000 万次的穆斯林祈祷应用、一款检测高速公路测速摄像头的应用，以及其他热门应用；Bitdefender 写道，研究人员识别出 11 款应用，而 SiliconANGLE 报道称 Google 下架了数十款。据估计，带有该 SDK 的应用至少安装在 6000 万台 Android 设备上。

## 个人可以做什么

来源没有给出具体步骤。Bitdefender 指出，Google 从其商店下架这些应用，并不能阻止仍安装着这些应用的手机继续被收集数据。

## 存在争议或尚不清楚之处

这些报道通过公司记录和网站注册信息，把 Measurement Systems 与弗吉尼亚州的一家国防承包商联系起来，这家承包商为美国国家安全机构从事网络情报、网络防御和情报截收工作。据 Bitdefender 引述，AppCensus 发现该公司的域名由弗吉尼亚州公司 VOSTROM Holdings 注册，后者也注册了 Packet Forensics。Measurement Systems 表示这些指控不实，并称其与美国国防承包商没有任何关联。美国国防部在回应报道时表示，它会购买公开的和商业上可获得的数据，为其对外国威胁的分析提供参考。来源没有确定是谁收到了这些被收集的数据。

## 来源

- SiliconANGLE，[Google removes Android apps with spyware linked to US security agencies](https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/)，2022 年 4 月 6 日。
- Bitdefender，[Google Removes Spying Apps from Store; Data Possibly Collected by US Agencies](https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies)，2022 年 4 月 8 日。
