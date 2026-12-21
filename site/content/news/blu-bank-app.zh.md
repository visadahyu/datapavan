---
title: "Datapavan 实验室：Blu 银行应用在打开时读取剪贴板，并连接了两家营销服务"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "在本项目自己的一部 Android 11 手机上，萨曼银行（Bank Saman）旗下数字银行的应用 Blu 的 3.11.0.40 版在打开时读取了剪贴板；Android 11 对此不显示任何提示。使用期间，除银行自己的服务器外，它还连接了营销分析服务 WebEngage 和安装归因服务 AdTrace。它的正式发布版本还带有开发和测试服务器，以及一项指向开发服务器的崩溃报告设置；它的代码能读取设备标识符、位置和联系人，并检测 root、VPN、模拟器和无障碍服务。最后这几点是在代码中读到的，并未在运行中看到。"
  why: "它能读取打开前复制的任何内容，例如密码或一次性验证码，而 Android 11 及更早版本不会提示。打开前清空剪贴板、继续拒绝位置和联系人权限，能限制它可以得到的信息；重置广告 ID 则能限制广告和营销服务在不同应用之间关联的信息。"
  disputed: "按照 Datapavan 公布的关于应用自身行为的规则，没有询问该银行。这次测试只涵盖 2026 年 11 月 12 日在一部手机上的一个版本；当前版本 3.12.0.43 未经测试。"
---
