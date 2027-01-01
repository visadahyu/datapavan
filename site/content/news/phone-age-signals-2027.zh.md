---
title: "苹果和 Google 将把用户的年龄段告诉应用，在一些地方无法拒绝"
date: 2026-12-23
categories: ["law", "data"]
params:
  head: "苹果和 Google 将向应用提供你的年龄段，部分地区为强制"
  source: "Apple"
  link: "https://developer.apple.com/support/age-assurance/"
  source2: "Android Developers (Google)"
  link2: "https://developer.android.com/distribute/age-appropriate-experiences/regional-protections"
  what: "从 2027 年 1 月起，更多手机用户的年龄段会被提供给任何提出请求的应用，而他们无法拒绝。苹果说，对于 1 月 1 日起在加利福尼亚州创建的 Apple 账户，它会自动分享年龄段。Google 说，从 1 月起，Google Play 对加州和巴西的用户强制这样做。根据两家公司的页面，它们在得克萨斯州已经在分享。在其他大多数地方，由用户本人或孩子的家长决定。两家公司的页面都说明，应用得到的是一个年龄段，例如 13 至 15 岁或 18 岁及以上，而不是出生日期。"
  why: "这项规则是为儿童制定的，但也涵盖成年人：应用会得知某人已满 18 岁。它还可能得知年龄是如何确定的，例如由本人申报，还是经过核验。在强制分享的地方，Google 的设置固定为“始终分享”，无法更改。苹果的设置在那里也是“始终分享”，更改受到限制。在其他地方，设置最初是先询问，用户也可以选择永不分享。"
  disputed: "苹果的几个页面说法不一。关于加州，面向开发者的页面说的是 1 月 1 日起创建的账户，面向用户的页面说的是 12 月 29 日起创建的账户。关于巴西，一个页面说由用户或家长同意分享，另一个说无法关闭。电子前哨基金会（EFF）说，加州的法律会导致审查，并使更多个人数据面临风险。Google 说，它对美国各州法律的某些部分在隐私和信任方面有所担忧。"
---

## 背景

如今有若干法律要求应用知道用户是不是儿童。苹果和 Google 各用一个工具来应对，分别是 Declared Age Range 和 Play Age Signals。应用向该工具提出请求，手机系统或应用商店则回复一个年龄段。

加州众议院一个委员会 2026 年 4 月的分析介绍了该州法律当时的内容。设置账户时，由成年人填写使用该设备的儿童的年龄或出生日期。应用在被下载和启动时必须请求年龄段。只有在法律要求的范围内，应用才可以把它转交他人。

## 事件经过

12 月 23 日，苹果更新了面向开发者的页面。在加州，从 2027 年 1 月 1 日起，未满 18 岁的人开设新的 Apple 账户时，必须由家长或监护人确认其年龄。在亚拉巴马州，由于该州尚未完成相关规则，苹果已暂停其计划；Google 预计 2027 年年中在那里开始。

**应用从 Google Play 得知什么：**

- 四个年龄段之一：0 至 12 岁、13 至 15 岁、16 至 17 岁，或 18 岁及以上。应用也可以改为自行设定最多三个年龄界限。
- 一个表示年龄来源的代码：由本人申报、由家长管理，或经过核验，例如使用信用卡、自拍或身份证件。只有在强制核验的地方才会提供有关核验的代码。

Google 的条款只允许应用把这一回复用于提供适龄内容，不得用于广告或用户画像。

**应用从苹果得知什么：** 年龄段，以及表明年龄如何确定的信号。如果用户未成年，应用还可能得知某些家长控制功能是否已打开。

**用户是否会被告知。** 在美国强制分享的州，Google 不会在应用中显示任何询问。苹果说，得克萨斯州的用户会在年龄段被分享时收到通知；而它关于加州的说明没有提到通知。

## 受影响的人群

- **得克萨斯州：** 根据苹果面向开发者的页面，是 2026 年 6 月 4 日以来创建的账户；在 Google Play 上，是 Google 认定符合条件的用户。
- **加利福尼亚州：** 根据苹果面向开发者的页面，是 2027 年 1 月 1 日起创建的账户，根据其面向用户的页面，则是 2026 年 12 月 29 日起创建的账户（需 27.3 或更高版本）；从 1 月起的 Google Play 用户。
- **巴西：** 从 1 月起的 Google Play 用户。苹果的情况见上文。
- **其他所有地方：** 应用可以询问，用户或家长可以拒绝。苹果说，针对其账户的新年龄规则不久将在印度尼西亚和阿联酋实施，并把犹他州和路易斯安那州标为“即将推出”。

## 个人可以做什么

- **Android：** 在 Google Play 商店中点按个人资料照片，然后依次选择“设置”“年龄分享与家庭”（可能显示为英文 Age sharing and family）“分享年龄段信息”。选项有“始终分享”“分享前询问”（默认）和“永不分享”。同一页面还列出曾经提出请求的应用。
- **iPhone：** 在“设置”中点按自己的姓名，然后选择“个人信息”“App 年龄段”。那里会显示哪些应用请求过年龄段、哪些已经得到。对于“家人共享”群组中的孩子，由家长在“设置”的“家人共享”中设定。
- **加州，苹果：** 苹果说，使用新账户、不愿证明年龄的成年人可以继续使用设备，但不能下载分级为 18+ 的应用。

## 存在争议或尚不清楚之处

广告行业刊物 PPC Land 指出，苹果 12 月 23 日的页面没有说明将如何处理加州此前已有的账户。苹果 12 月 29 日面向用户的页面也没有澄清这一点：它只提到新账户，但关于分享的那句话以“对于所有账户”开头。各个来源都没有说明有多少应用会请求年龄段。

数字权利组织 EFF 认为，应用可能为规避责任而把年轻人拒之门外，年龄信息也会落入更多公司手中。加州众议院的分析则说，这项法律使应用无法对儿童在使用它们这一事实视而不见。

## 来源

- Apple，[Age assurance frameworks and updates](https://developer.apple.com/support/age-assurance/)，2026 年 12 月 23 日。
- Google，[Regional age-related protections on Play](https://developer.android.com/distribute/age-appropriate-experiences/regional-protections)，2026 年 12 月 15 日。
- Google，[Understand age signals responses](https://developer.android.com/google/play/age-signals/understand-age-signals-responses)、[Request age signals](https://developer.android.com/google/play/age-signals/request-age-signals) 和 [Play Age Signals overview](https://developer.android.com/google/play/age-signals/overview)，2027 年 1 月 1 日查阅。
- Google，[About age range sharing on Google Play](https://support.google.com/googleplay/answer/17232873)，2027 年 1 月 1 日查阅。
- Google，[Changes to Google Play for upcoming app store bills for users in applicable US states](https://support.google.com/googleplay/android-developer/answer/16569691)，2027 年 1 月 1 日查阅。
- Apple，Apple 账户的年龄要求：[加利福尼亚州](https://support.apple.com/en-us/149442)，2026 年 12 月 29 日；[巴西](https://support.apple.com/en-us/126783)，2026 年 10 月 26 日。
- Apple，[Share your age range with apps](https://support.apple.com/en-us/122770)，2026 年 9 月 14 日；[Age Range for Apps & Privacy](https://www.apple.com/legal/privacy/data/en/age-range-for-apps/)，2027 年 1 月 1 日查阅。
- California State Assembly, Committee on Privacy and Consumer Protection，[对 AB 1856 的分析](https://apcp.assembly.ca.gov/system/files/2026-04/ab-1856-wicks-apcp-analysis.pdf)，2026 年 4 月 21 日。
- PPC Land，[California gets Apple's age checks on January 1. Alabama gets a pause](https://ppc.land/california-gets-apples-age-checks-on-january-1-alabama-gets-a-pause/)，2026 年 12 月 27 日。
- Electronic Frontier Foundation，[A.B. 1043's Internet Age Gates Hurt Everyone](https://www.eff.org/deeplinks/2026/03/ab-1043s-internet-age-gates-hurt-everyone)，2026 年 3 月 12 日。
