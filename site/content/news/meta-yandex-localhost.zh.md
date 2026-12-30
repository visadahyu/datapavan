---
title: "Facebook、Instagram 和 Yandex 应用通过本地通道将网页浏览与用户关联"
date: 2025-06-03
categories: ["data"]
params:
  head: "Meta 和 Yandex 应用曾将网页浏览与用户关联"
  source: "Local Mess researchers (IMDEA Networks, KU Leuven, Radboud University)"
  link: "https://localmess.github.io/"
  source2: "Privacy International"
  link2: "https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model"
  what: "研究人员发现，网站上的 Meta 和 Yandex 脚本通过手机自身的本地端口，把标识符传给这两家公司的 Android 应用，从而将网页访问与用户关联，即使在无痕模式下也是如此。研究人员称，在 2025 年 6 月披露后，两家公司都已停止。"
  why: "这不需要任何 Android 权限，所以手机的权限界面上看不出这种关联。"
  disputed: "Meta 表示正在与 Google 商讨在 Google 政策如何适用方面可能存在的沟通误解；它没有给出其他解释。在所查阅的来源中没有找到 Yandex 的公开回应。"
---

## 背景

网站经常嵌入大公司的跟踪脚本，例如 Meta Pixel 和 Yandex Metrica，用来衡量访问量和广告效果。这些脚本本身看到的只是一个浏览器，而不是某个已知的人：例如，Meta 的 _fbp Cookie 在每个网站上都不一样。Android 允许任何有网络访问权限的应用在“localhost”（手机的内部网络地址）上监听，而同一部手机上的浏览器无需询问用户就能访问它。

## 事件经过

2025 年 6 月 3 日，来自 IMDEA Networks、鲁汶大学（KU Leuven）和拉德堡德大学的研究人员发布了“Local Mess”。他们发现，Meta 的 Facebook 和 Instagram 应用以及 Yandex 的多款应用（包括地图、导航、浏览器和搜索）在固定的本地端口上悄悄监听。当用户随后在手机浏览器中访问带有 Meta Pixel 或 Yandex Metrica 的网站时，脚本就会通过这些端口把标识符传给应用。

在 Meta 的案例中，Pixel 把 _fbp Cookie 发送给 Facebook 或 Instagram 应用，应用再把它连同用户的持久标识符一起发给 Meta，从而把网页访问与一个已登录的账户关联起来。在 Yandex 的案例中，应用把手机的 Android 广告 ID 和其他标识符返回给脚本，再由脚本发送到 Yandex 的服务器。研究人员认为，Yandex 自 2017 年起使用这种方法，Meta 则自 2024 年 9 月起使用。

他们对访问量最高的 100,000 个网站进行抓取后发现，从欧洲访问时约有 15,700 个网站、从美国访问时约有 17,200 个网站上的 Meta Pixel 会向 localhost 发送数据，Yandex Metrica 则约有 1,300 个网站。在其中大多数网站上，即使没有接受 Cookie 也会发生这种情况。研究人员还表明，由于 Yandex 的方法使用的是普通网页请求，任何在同一端口上监听的其他应用都能读取用户访问了哪些网站；他们没有发现有其他应用这样做。

论文发布当天，研究人员写道，Meta 的 Pixel 脚本已停止向 localhost 发送数据，相关代码几乎已全部删除，Yandex 也已停止。他们经同行评审的论文已被 2026 年第 35 届 USENIX Security Symposium 接收。

## 受影响的人群

安装了 Facebook、Instagram 或上述 Yandex 应用，并访问过带有这些脚本网站的 Android 用户。研究人员说，即使用户没有在浏览器中登录、使用了无痕模式或清除了 Cookie，这种方法依然有效。在他们的测试中，Chrome 和 Edge 受两种方法影响，Firefox 受 Yandex 的方法影响，DuckDuckGo 受影响极小，Brave 则两种都不受影响。他们没有在 iOS 上发现这种情况的证据，但表示在技术上是可能的。

## 个人可以做什么

研究人员说，Android 的权限控制、无痕模式、重置广告 ID 和清除 Cookie 都无法阻止这种方法。修复来自研究人员披露后的浏览器厂商：2025 年 5 月 26 日发布的 Chrome 137 会拦截这些端口和 Meta 使用的技术，起初只针对部分用户；Firefox 139 会拦截这些端口；DuckDuckGo 修改了其拦截列表；Brave 此前就已在访问 localhost 前征求同意。使用带有这些保护措施的最新版浏览器，是来源中描述的做法。

## 存在争议或尚不清楚之处

据 Privacy International 报道，Meta 与 Google 进行了讨论，“以解决在其政策适用方面可能存在的沟通误会”，并在研究发布当天移除了相关代码，没有作出任何解释。在所查阅的来源中没有找到 Yandex 的公开回应。研究人员说，Meta 和 Yandex 都没有公布有关这种方法的任何文档，Meta 也没有向 2024 年在其论坛上询问此事的开发者作出解释。Meta 为何在论文发布当天停止这种做法，目前不得而知。

## 来源

- Local Mess 研究人员（IMDEA Networks、KU Leuven、Radboud University），[Disclosure: Covert Web-to-App Tracking via Localhost on Android](https://localmess.github.io/)，2025 年 6 月 3 日，其后有更新。
- Privacy International，[Meta and Yandex break security to save their business model](https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model)，2025 年 7 月 16 日。
