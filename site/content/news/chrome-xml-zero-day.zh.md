---
title: "Google 修复一个已被用于攻击的 Chrome 漏洞，修复版本为 157.0.8103.50"
date: 2026-11-09
categories: ["flaws"]
params:
  head: "Chrome 157.0.8103.50 修复已被用于攻击的漏洞"
  source: "Google Chrome Releases"
  link: "https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html"
  source2: "SOCRadar"
  link2: "https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/"
  what: "Google 表示，它知道针对 CVE-2026-125350 的漏洞利用已在外流传；这是 Chrome XML 处理中的一个释放后使用漏洞。Google 于 11 月 9 日在 Chrome 157.0.8103.50 中修复了它，Chrome Android 版也包括在内。美国网络安全和基础设施安全局（CISA）于 11 月 10 日将其列入已被利用漏洞清单。"
  why: "其他基于 Chromium 的浏览器在其开发者发布修复之前，仍带有这段存在漏洞的代码。"
  disputed: "Google 没有说明谁遭到攻击、漏洞利用如何投放，并可能在大多数用户更新之前限制公开该漏洞的细节。"
---

## 背景

零日漏洞是指在修复程序推出之前就被攻击者利用的漏洞。Chrome 与其他浏览器一样，会处理 XML 文档，并可用 XSLT 样式表对其进行转换。正如 SOCRadar 所解释的，释放后使用（use-after-free）是一种内存错误：程序在释放一块内存后仍继续使用它，这可能让能够控制这块内存内容的攻击者破坏浏览器的状态。

## 事件经过

2026 年 11 月 9 日（星期一），Google 将 Chrome 稳定版渠道更新为 Windows 和 Mac 版 157.0.8103.50/.51、Linux 版 157.0.8103.50，其中包含九项安全修复。其中一项 CVE-2026-125350 被评为“高”危，描述仅为“use after free in XML”。Google 写道：“Google 已知晓 CVE-2026-125350 的漏洞利用程序在野外存在。”据版本说明，该漏洞由两方报告，第二方于 11 月 6 日匿名报告。

同一天，Google 发布了 Android 版 Chrome 157.0.8103.50，并在随后几天通过 Google Play 推送；Google 表示，除非另有说明，Android 版包含与对应桌面版相同的安全修复。

威胁情报公司 SOCRadar 于 11 月 11 日报道，美国网络安全和基础设施安全局（CISA）已于 11 月 10 日将该漏洞加入其已知被利用漏洞目录，并将 11 月 24 日定为美国联邦民事机构修复它的期限。SOCRadar 称这是 2026 年第八个被利用的 Chrome 零日漏洞。根据对 Chromium 公开修复的解读，SOCRadar 认为该漏洞出在 Chrome 自带的 libxslt 副本中，这是一个用于应用 XSLT 样式表的库；Google 尚未证实这一解读。

## 受影响的人群

Android、Windows、Mac 和 Linux 上 157.0.8103.50 之前的 Chrome，以及 Windows 和 Mac 上 Extended Stable 渠道 156.0.8078.96 之前的 Chrome。SOCRadar 指出，11 月 3 日以 157.0.8103.38/.39 发布的首批 Chrome 157 版本仍然存在漏洞。所有基于 Chromium 的浏览器在其开发者推出修复之前都带有这段有漏洞的代码：SOCRadar 报道，Vivaldi 已推出日期为 11 月 10 日的桌面版和 Android 版更新，而当时微软、Brave 和 Opera 尚未公开将任何版本与此漏洞联系起来。

## 个人可以做什么

将 Chrome 更新到 157.0.8103.50 或更高版本；在 Android 上通过 Google Play 更新。SOCRadar 指出，Chrome 会在后台下载更新，但修复只有在重启浏览器后才会生效。使用其他基于 Chromium 的浏览器的人应查看该浏览器开发者的版本说明，而不是想当然地认为较新的版本已包含修复。

## 存在争议或尚不清楚之处

Google 没有点名攻击者、其目标或攻击规模，也没有解释漏洞利用程序是如何投递的。SOCRadar 说，经过特制的网页内容是最可能的途径，但称这只是推断，并指出 Google 没有说明攻击是否结合了第二个漏洞来逃逸 Chrome 的沙盒。Google 表示，在大多数用户完成更新之前，漏洞详情可能会继续受到限制；如果漏洞位于其他项目也在使用且尚未修复的第三方库中，限制时间还会更长。SOCRadar 报道，截至 11 月 11 日，上游 libxslt 库尚未发布任何修复。其他嵌入 libxslt 的软件是否存在同样的漏洞，尚未得到证实。

## 来源

- Google Chrome Releases，[Stable Channel Update for Desktop](https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html)，2026 年 11 月 9 日。
- SOCRadar，[CVE-2026-125350: Google Fixes Exploited Chrome XML Zero-Day](https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/)，2026 年 11 月 11 日。
- Google Chrome Releases，[Chrome for Android Update](https://chromereleases.googleblog.com/2026/11/chrome-for-android-update_01533302390.html)，2026 年 11 月 9 日。
