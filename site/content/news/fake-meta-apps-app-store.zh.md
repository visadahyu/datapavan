---
title: "假冒 Meta Muse 和 Ads Manager 的 iPhone 应用瞄准 Facebook 账户"
date: 2026-12-17
categories: ["malware", "data"]
params:
  head: "App Store 上的假冒 Meta Muse 和 Ads Manager 应用"
  source: "Hussein Saleh"
  link: "https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/"
  source2: "Fox News"
  link2: "https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts"
  what: "独立研究员 Hussein Saleh 于 12 月 1 日和 17 日报告称，苹果 App Store 上一些冒充 Meta 助手 Muse 或 Ads Manager 的应用，其设计目的是夺取 Facebook 账户。他发现，这些应用以无害工具的面目通过苹果审核，随后由服务器在其中开启 Facebook 登录。登录页面是 Facebook 的真实页面，但在应用自己的浏览器窗口中打开，应用可以在那里读取已登录的会话。其中几款购买了广告，在商店搜索中排到 Meta 自家应用之前。苹果确认已移除 11 月的 19 款应用，并称其中 9 款能在获批后改变运行方式。"
  why: "双重验证在这里帮不上忙：用户登录的是真正的 Facebook，会话是在登录之后被取走的。Saleh 说，出于同样的原因，只更改密码可能不够，还必须退出其他会话。苹果从商店移除的应用仍可能留在手机上。此事还表明，在官方商店上架，哪怕排在搜索首位，也不能证明应用出自它所标称的公司。"
  disputed: "Saleh 检查了 11 月 19 款应用中的 3 款；其余的因符合同一模式而被他计入。在一款 Muse 应用中，他抓取数据时登录界面已经下发，但仍处于关闭状态；他认为有一个加密字段写明了会话的发送去向，但未能打开。这款应用会把会话发送出去，是他根据早先的应用作出的推断。没有找到苹果对 Muse 应用的回应，也不清楚有多少账户被夺取。"
---

## 背景

应用进入 App Store 之前，要经过苹果审核。Saleh 说，他在 2025 年 7 月 19 日首次向苹果报告了这种手法。当时的应用打开后是记事本、地图或钱包，之后会显示 Facebook 登录界面。他用 Meta 的一个测试账户登录了其中一款。两到四小时内，该账户就失去了广告账户和业务资产组合，还出现了并非由他撰写的帖子。据他讲述，苹果移除了这些应用，但以不属于其产品安全团队的职责范围为由关闭了他的报告。

2026 年 9 月 8 日，Meta 推出了个人 AI 智能体 Muse。这类应用由此有了可以仿冒的新名称。

## 事件经过

**11 月，** 19 款外观类似 Meta Ads Manager 或 Meta Business Suite 的应用在 18 日至 30 日之间获批，每款都使用不同的开发者账户。11 月 30 日和 12 月 1 日，其中两款先后在“ads manager”的搜索结果中占据付费位置，排在 Meta 自家应用之前。在一次测试中，一款应用在飞行模式下是商务工具，联网几秒后就变成了“Meta Ads Manager”，其间没有更新。在他检查的 3 款应用中，Saleh 找到了 Facebook 会话 Cookie（让用户保持登录状态的小文件）的名称，以及读取 Cookie 和上传数据的功能。他于 12 月 1 日发布报告，到 12 月 2 日，19 款应用已全部下架。

**12 月，** 新的应用仿冒了 Muse 或 Business Suite 的标志。Saleh 对其中一款 Muse Agent - Advertisers 的抓包显示，每次启动时，服务器都会向它下发一整套 Facebook 登录界面，并带有一个设为关闭的开关。他还录下了另一款应用 Agen AI – Profit Tracker 在没有更新的情况下变成带有 Facebook 登录的“Meta Agen AI”的过程。他写道，从该服务器自己的页面来看，这是一项其他人也可以注册、并用于自己应用的服务。他的追踪列表显示，他认为与这台服务器有关的应用到 12 月 19 日均已移除。

## 受影响的人群

在 iPhone 或 iPad 上安装过其中某款应用，并在其中登录了 Facebook 的人。Saleh 说，有了会话，攻击者就能接触到该账户控制的一切：公共主页、广告账户及其预算，以及关联的 Instagram 和 WhatsApp 账户。

截至 2026 年 12 月 25 日查阅时，他的追踪列表统计了自 2025 年 7 月以来的 39 款假冒 Meta 应用，其中 38 款已被移除。有几款只是借用 Muse 的名称收费，他没有在其中发现 Facebook 登录。

## 个人可以做什么

- 登录之前，在商店中查看开发者名称。Meta 自家的应用由 Meta Platforms, Inc. 发布。
- 如果第一条搜索结果标有广告字样，不要轻信它。
- 将手机上的应用与追踪列表或 Fox News 列表中的名称对照。在 iPhone 上，可在“设置”的“通用”>“iPhone 存储空间”中查看应用。
- 如果通过这类应用登录过，应删除该应用，用可信的设备更改 Facebook 密码，并退出所有其他会话：在账户中心或 Meta 账户设置中打开“密码和安全”>“登录位置”。Saleh 提醒，被盗的会话在那里可能看起来就像你自己的登录。
- 管理业务账户的人还应查看是否有陌生的管理员和合作伙伴，并检查支付方式和近期支出。
- Fox News 建议保持双重验证开启：它仍能防范许多其他攻击。

## 存在争议或尚不清楚之处

苹果告诉 Fox News，19 款应用中有 9 款带有在获批后改变应用的功能；它没有说 19 款都是如此。苹果还表示，相关开发者已被或正在被移出其开发者计划。Meta 的一位发言人称这些应用背后的人“highly adversarial”（大意为“极具对抗性”），并建议只从 Meta 的官方商店页面下载 Ads Manager。

The Hacker News 将 5 款 Muse 应用列为夺取 Facebook 账户的应用。Saleh 的追踪列表则称，其中的 Muse Ai Prompt Helper: Agent 是对使用收费，并没有窃取会话。

目前不清楚这些应用背后是谁。Saleh 强调，商店中的卖家名称可能是买来的、虚构的或盗用的身份，因此本文不列出任何一个。

## 来源

- Hussein Saleh，[Fake Meta Muse AI Apps Are Stealing Facebook Accounts on the App Store](https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/)，2026 年 12 月 17 日。
- Fox News，[Apple removes 19 fake apps targeting Facebook accounts](https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts)，2026 年 12 月 14 日。
- Hussein Saleh，[19 Fake Meta Ads Manager Apps Passed App Store Review in 12 Days. Apple Sold Two of Them Its Top Ad Slot](https://husseinsaleh.com/2026/12/01/fake-meta-ads-manager-apps-pass-app-store-review-apple-ads/)，2026 年 12 月 1 日，2026 年 12 月 2 日更新。
- Hussein Saleh，[The Fake Meta Apps Apple Keeps Approving](https://husseinsaleh.com/fake-meta-apps-tracker/)，2026 年 12 月 25 日查阅。
- The Hacker News，[Five Fake Meta Muse Apps on Apple's App Store Hijack Facebook Accounts Despite 2FA](https://thehackernews.com/2026/12/five-fake-meta-muse-apps-on-apples-app.html)，2026 年 12 月 19 日。
