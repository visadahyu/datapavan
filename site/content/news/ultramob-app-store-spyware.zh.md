---
title: "UltraMob：伪装成手机客服支持的间谍软件，在苹果 App Store 上存在了六个月"
date: 2026-11-30
categories: ["spyware", "malware"]
params:
  head: "UltraMob：在 App Store 上存在六个月的间谍软件"
  source: "Osservatorio Nessuno"
  link: "https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html"
  what: "意大利数字权利组织 Osservatorio Nessuno 于 11 月 30 日报告称，2026 年在苹果 App Store 上架约六个月的 iPhone 应用 MySupport 是商业间谍软件。该组织把这款间谍软件命名为 UltraMob，并认为它出自意大利公司 Robco SpA。用代码激活后，这款 iPhone 应用可以录音、跟踪手机位置，并复制联系人和照片。功能更多的 Android 版本则通过仿冒意大利电话公司客服支持页面的网页提供。冒充一家医院和一种彩票的网页也诱导人们安装这款间谍软件。"
  why: "两个版本都不会自己进入手机：必须有人安装它，并授予它所要求的权限。因此，警示信号就是这种要求本身。如果某个客服支持页面或来电者要求你安装商店以外的应用、关闭 Play Protect、开启无障碍权限、运行快捷指令或输入代码，就要提高警惕。这款 iPhone 应用还表明，能在官方商店上架并不能证明应用是安全的。"
  disputed: "把它归于 Robco 是研究人员自己的判断，依据是共用的服务器、相符的名称和公司登记资料。Security Affairs 报道称，Robco 和一家关联公司 Makrovision 没有回复发去的信息；在各来源中没有找到这两家公司的任何回应。苹果表示，它移除该应用是因为其中隐藏的代码违反其规定收集用户数据。Security Affairs 还报道称，研究人员没有发现受感染的受害者；各来源也没有说明是谁使用了这款间谍软件。"
---

## 背景

Osservatorio Nessuno 是一个由志愿者运作的非营利组织，它把 UltraMob 称为低成本间谍软件。这类间谍软件不靠尚无人知晓的漏洞入侵，而是靠一套说辞，让人们自己安装它并批准它的权限。2026 年 4 月，该组织介绍过另一个来自意大利的例子 Morpheus，它与另一家公司有关联。

## 事件经过

该组织于 2026 年 2 月开始研究。10 月 1 日，通过一个合作伙伴首次联系了苹果；按该组织的时间线，苹果于 10 月 7 日移除了 MySupport。报告于 2026 年 11 月 30 日发布。

**在 iPhone 上，** MySupport 自称是检查网络覆盖的工具。一项音频测试要求用户复述数字，应用由此获得了麦克风权限。删除重复联系人和重复图片的功能，则让它获得了通讯录和照片图库的权限。只有当用户运行了一条快捷指令（用于苹果“快捷指令”应用的自动化操作），并输入“Pro”版本的代码之后，监视才会开始。研究人员认为，代码只发给选定的人，可能是通过电话或短信。9 月 30 日的最后一个版本还能通过一个当时已经公开的漏洞读取 WhatsApp 聊天。这在 iOS 26.0 至 26.6.1 以及 iOS 27.0 的一个测试版上有效；苹果此后已修复该漏洞。

**在 Android 上，** 仿冒的客服支持页面提供一款名为 Smart Scan 的应用。据 The Hacker News 报道，至少在一个案例中，页面上的说明让人关闭 Google Play Protect、允许安装来自未知来源的应用，并授予无障碍权限。有了这一权限，该应用就在一个假的等待画面背后为自己授予更多权限。随后它可以：

- 录音、录屏和拍照；
- 在 WhatsApp、Telegram 和 Facebook Messenger 的聊天被打开时读取其内容；
- 收集浏览记录和 Gmail 通知；
- 隐藏自己的应用图标，使用“Impostazioni”（意大利语，意为“设置”）这个名称，并阻止移除它的尝试。

## 受影响的人群

这些网页冒充的是电话公司 Very Mobile、TIM、Vodafone、WindTre、Lyca Mobile 和 Kena Mobile，医院 Istituto Ortopedico Rizzoli 的病历页面，以及 Lotto 彩票。报告说的是这些名称被冒用，而不是它们参与其中。这些网页只有意大利语版本，但该间谍软件也支持设为其他语言的手机，包括英语、法语和阿拉伯语。

估算下载量的 Sensor Tower 认为，MySupport 的下载量不到 5000 次。这并不能说明有多少人激活了这款间谍软件。

## 个人可以做什么

对于可能成为目标的人，报告建议进行以下检查：

- 回想一下：在收到消息、接到电话或遇到服务中断之后，是否有人要求你安装软件、打开链接、运行快捷指令或输入激活码？
- 在 WhatsApp、Signal 和 Telegram 中，查看已关联设备或活跃会话的列表。结束你不认识的，并更改该应用的 PIN 码或密码。
- 在你的 Google 账号中，将不认识的设备退出登录，并开启两步验证。
- 在 Android 上，打开“设置”，再打开“无障碍功能”，查看有哪些下载的应用在那里处于开启状态。
- 在 iPhone 上，查看“快捷指令”应用中是否有不是你自己创建的快捷指令。在“设置”的“隐私与安全性”中，查看哪些应用可以使用麦克风、通讯录、照片和位置。
- 查看电池用量，留意列表靠前位置是否有陌生的应用，或看起来像系统组件的应用。

如果发现异常，请联系 Osservatorio Nessuno 或你信任的援助组织，并尽可能不要先删除该应用：这有助于分析。

## 存在争议或尚不清楚之处

研究人员认为，商店中显示的发布者 MKV Srls 是一家现已注销的公司，用它是为了不暴露主要公司的名称。另有一家同名公司仍在经营，研究人员指的不是那一家。他们只能检查一个 Android 样本，即仿照 Very Mobile 样式的那个，并坚信其他网页使用的是同一款间谍软件。各来源的日期也有出入：The Hacker News 援引 Sensor Tower 称，MySupport 于 2026 年 3 月 31 日发布，而研究人员列出的最早版本是 4 月 2 日的；Security Affairs 指出，404 Media 把该应用从 App Store 移除的时间定在 9 月下旬，而不是 10 月 7 日。

## 来源

- Osservatorio Nessuno，[UltraMob: Android and iOS Spyware framework](https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/)，2026 年 11 月 30 日。
- The Hacker News，[Commercial iPhone Spyware UltraMob Went Undetected on Apple's App Store for Six Months](https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html)，2026 年 12 月 5 日。
- Security Affairs，[UltraMob: Italian Spyware That Got Onto Apple's App Store](https://securityaffairs.com/204381/malware/ultramob-italian-spyware-that-got-onto-apples-app-store.html)，2026 年 12 月 1 日。
