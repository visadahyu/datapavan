---
title: "Datapavan 实验室：Blu 银行应用在打开时读取剪贴板，并连接了两家营销服务"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  head: "Blu 银行应用在打开时读取剪贴板"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "在本项目自己的一部 Android 11 手机上，萨曼银行（Bank Saman）旗下数字银行的应用 Blu 的 3.11.0.40 版在打开时读取了剪贴板；Android 11 对此不显示任何提示。使用期间，除银行自己的服务器外，它还连接了营销分析服务 WebEngage 和安装归因服务 AdTrace。它的正式发布版本还带有开发和测试服务器，以及一项指向开发服务器的崩溃报告设置；它的代码能读取设备标识符、位置和联系人，并检测 root、VPN、模拟器和无障碍服务。最后这几点是在代码中读到的，并未在运行中看到。"
  why: "它能读取打开前复制的任何内容，例如密码或一次性验证码，而 Android 11 及更早版本不会提示。打开前清空剪贴板、继续拒绝位置和联系人权限，能限制它可以得到的信息；重置广告 ID 则能限制广告和营销服务在不同应用之间关联的信息。"
  disputed: "按照 Datapavan 公布的关于应用自身行为的规则，没有询问该银行。这次测试只涵盖 2026 年 11 月 12 日在一部手机上的一个版本；当前版本 3.12.0.43 未经测试。"
---

## 背景

Blu 是 Blu Bank 的应用，Blu Bank 是萨曼银行（Bank Saman）旗下的数字银行。Datapavan 研究 Android 应用在手机上的行为，其关于其他开发者应用中发现的规则（ADR 0064）规定，应用自身的行为，例如收集什么、发往何处、在手机上检查什么，无论开发者是谁，都直接公开。本次发现属于这一类，因此发布前没有询问该银行。

## 事件经过

2026 年 11 月 12 日，本项目在自己的一部 Android 11 手机上测试了从文件安装的 Blu 3.11.0.40 版（包名 com.samanpr.blu）。项目观察了两次：一次是在打开应用时，一次是在使用过程中观察了约两分钟。网络连接读取自手机本身的套接字表，第一次观察时还读取自本项目的网络组件；应用对剪贴板的使用读取自 Android 对每个应用访问受保护操作所作的记录。应用的安装文件也在一台电脑上被读取，但从未在那里运行。

观察到的情况：

- **剪贴板。** 第二次观察时，Android 的记录显示 Blu 最后一次读取剪贴板的时间正是它被打开的时刻；在两分钟的使用过程中它没有再次读取。Android 11 在应用读取剪贴板时不显示任何提示。Blu 如何处理读到的内容，没有观察到。
- **两项营销服务。** 使用期间，Blu 连接了银行自己的服务器，以及营销分析服务 WebEngage 和安装归因服务 AdTrace。根据 Blu 自己的日志，在 Blu 失去焦点的同一秒，它与 WebEngage 打开了一个新连接。第一次观察时，在打开后的两分钟内，它只连接了 WebEngage。这些连接的内容经过加密，没有被读取。

在代码中读到但未在运行中观察到的情况：

- 正式发布版本中写有银行自己域名下的两个主机名，从名称看分别是开发服务器和测试服务器；
- 其中有一项 Sentry（一项崩溃报告服务）的设置，指向一个名为开发服务器的主机；没有观察到与它的连接；
- 无论是 Blu 自己的代码还是它所带库的代码，都能读取设备标识符、广告 ID、SIM 卡运营商、位置、联系人、剪贴板和 WLAN 网络名称，并会检测 root、VPN、模拟器、应用修改工具和无障碍服务。这些是代码能做的事，并不证明它确实这样做了。

在测试手机上，相机、麦克风、位置、联系人和存储权限均未授予，因此测试期间 Android 会拒绝任何读取位置或联系人的请求。

## 受影响的人群

本发现涉及一部 Android 11 手机上的 3.11.0.40 版。2026 年 12 月 19 日，在所查的三个国家的商店中，Google Play 网页商店对该应用的包名均返回“未找到”；而该应用在 Android 应用商店 Cafe Bazaar 上的页面显示的是 2026 年 12 月 14 日更新的 3.12.0.43 版。该版本未经测试。

## 个人可以做什么

本项目的发现页面建议：打开 Blu 之前先复制一段无关紧要的内容，以免剪贴板里留有敏感信息（有些输入法也能清空剪贴板），在 Android 12 及更高版本上，留意应用读取其他应用复制的内容时 Android 显示的简短提示；除非您使用的功能需要，否则继续拒绝相机、位置和联系人权限；在 Android 设置中重置或删除手机的广告 ID；通过银行自己的渠道安装该应用并保持更新。

## 存在争议或尚不清楚之处

按照 ADR 0064 对应用自身行为的规定，没有询问该银行；如果银行作出回应，将在发现页面上引用。未经核查的方面：登录后应用的流量以及各个连接所传输的内容；3.11.0.40 以外的其他版本；读取标识符、位置或联系人的代码是否真的会被调用；应用的签名证书与银行公布的证书是否一致。这些发现基于一部手机、一个版本和一天的观察。

## 来源

- Datapavan，[Blu (bank app) 3.11.0.40: the clipboard, development hosts and marketing services](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md)，2026 年 12 月 19 日。
- Cafe Bazaar，[Blu 的应用页面](https://cafebazaar.ir/app/com.samanpr.blu)，2026 年 12 月 21 日查阅。
- Datapavan，[ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md)，2026 年 12 月 19 日。
