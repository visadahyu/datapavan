---
title: "美国联邦贸易委员会禁止 X-Mode 出售通过应用收集的敏感位置数据"
date: 2024-01-09
categories: ["law", "data"]
params:
  source: "US Federal Trade Commission"
  link: "https://www.ftc.gov/news-events/news/press-releases/2024/01/ftc-order-prohibits-data-broker-x-mode-social-outlogic-selling-sensitive-location-data"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/ftc-bans-data-broker-from-selling-americans-location-data"
  what: "一项于 2024 年 1 月提出、同年 4 月最终确定的命令，禁止 X-Mode（现名 Outlogic）出售通过其在其他应用中的 SDK、其自有应用和其他经纪商收集的敏感位置数据。美国联邦贸易委员会（FTC）与 Gravy Analytics 也达成了类似命令，并在 2026 年的一项拟议和解中与 Kochava 达成类似内容。"
  why: "FTC 称，这些数据来自普通应用内的一个 SDK，而且 X-Mode 没有可靠地遵守部分 Android 用户的退出选择。"
  disputed: "Outlogic 表示不同意 FTC 新闻稿所暗示的内容，并称 FTC 没有发现数据被滥用。"
---

## 背景

数据经纪商买卖从手机收集的位置数据。美国联邦贸易委员会（FTC）解释说，X-Mode 出售的原始位置数据与移动广告 ID（每部手机的唯一标识符）绑定，且未经匿名化处理：这些数据可以把一个人的手机与其去过的地点对应起来。X-Mode 通过嵌入其他公司应用中的软件开发工具包（SDK）、通过自己的应用以及向其他经纪商购买来收集这些数据。

## 事件经过

2024 年 1 月 9 日，FTC 宣布针对 X-Mode Social 和 Outlogic 发出一项拟议命令；Outlogic 是总部位于弗吉尼亚州的公司，X-Mode 于 2021 年把大部分业务转到了这家公司。这是 FTC 首次就收集和出售敏感位置数据与数据经纪商达成和解。

FTC 的起诉书指控该公司直到 2023 年 5 月都没有任何政策，从其出售的数据中剔除医疗和生殖健康诊所、宗教场所和家庭暴力庇护所等敏感地点，也没有防范买家如何使用这些数据。它把位置数据卖给了从房地产到金融行业的数百家客户，以及政府的私人承包商。FTC 表示，该公司没有确保其自有应用 Drunk Mode 和 Walk Against Humanity 的用户，或带有其 SDK 的应用的用户，充分知悉其位置数据将被如何使用，还向这些应用提供了没有说明谁将接收数据的隐私声明范本。起诉书称，它也没有尊重部分 Android 用户退出跟踪和个性化广告的请求。

该命令禁止该公司共享或出售敏感位置数据。它还必须删除此前收集的位置数据，除非消费者已表示同意或数据已被处理为非敏感数据；核实其数据供应商取得了知情同意；阻止买家把其数据与服务于 LGBTQ+ 人群的场所或抗议活动关联起来，或用其识别某个人；并实施一项隐私计划。FTC 于 2024 年 4 月 12 日正式确定了该命令。

FTC 后来又与其他经纪商达成了类似命令。2025 年 1 月 14 日，它正式确定了与 Gravy Analytics 及其子公司 Venntel 的命令，禁止它们出售敏感位置数据。2026 年 5 月 4 日，它宣布就其 2022 年起诉 Kochava 及其子公司 Collective Data Solutions 一案达成拟议和解，将禁止它们在未获得当事人明确、主动同意的情况下出售或共享敏感位置数据；FTC 的案件页面列出了日期为 2026 年 6 月 26 日的约定命令。

## 受影响的人群

通过带有 X-Mode SDK 的应用、X-Mode 自有应用或其采购数据的经纪商而被收集了位置信息的美国民众。来源没有点名那些第三方应用。

## 个人可以做什么

根据该命令，X-Mode/Outlogic 必须为人们提供一种简单、易于找到的方式，让他们撤回对收集和使用其位置数据的同意并删除这些数据，还要提供一种明确的方式，让他们询问自己的数据被出售或共享给了谁，或要求从所有接收者的数据库中删除。该命令还禁止该公司收集或使用已选择退出定向广告或跟踪的人的位置数据。

## 存在争议或尚不清楚之处

Outlogic 总裁对 The Markup 表示，公司不认同 FTC 新闻稿所暗示的内容，FTC 经过长期调查没有发现任何数据被滥用的情况，也没有提出这样的指控，而且 X-Mode 一直在合同中禁止客户把其数据与医疗设施等敏感地点关联起来。FTC 的指控只是指控，该公司已通过和解了结。

## 来源

- US Federal Trade Commission，[FTC Order Prohibits Data Broker X-Mode Social and Outlogic from Selling Sensitive Location Data](https://www.ftc.gov/news-events/news/press-releases/2024/01/ftc-order-prohibits-data-broker-x-mode-social-outlogic-selling-sensitive-location-data)，2024 年 1 月 9 日。
- BleepingComputer，[FTC bans data broker from selling Americans' location data](https://www.bleepingcomputer.com/news/security/ftc-bans-data-broker-from-selling-americans-location-data)，2024 年 1 月。
- US Federal Trade Commission，[FTC Finalizes Order with X-Mode and Successor Outlogic](https://www.ftc.gov/news-events/news/press-releases/2024/04/ftc-finalizes-order-x-mode-successor-outlogic-prohibiting-it-sharing-or-selling-sensitive-location)，2024 年 4 月 12 日。
- US Federal Trade Commission，[FTC Finalizes Order Prohibiting Gravy Analytics, Venntel from Selling Sensitive Location Data](https://www.ftc.gov/news-events/news/press-releases/2025/01/ftc-finalizes-order-prohibiting-gravy-analytics-venntel-selling-sensitive-location-data)，2025 年 1 月 14 日。
- US Federal Trade Commission，[FTC to Ban Kochava and Subsidiary from Selling Sensitive Location Data](https://www.ftc.gov/news-events/news/press-releases/2026/05/ftc-ban-kochava-subsidiary-selling-sensitive-location-data-settle-charges-they-sold-location-data)，2026 年 5 月 4 日，以及[案件页面](https://www.ftc.gov/legal-library/browse/cases-proceedings/ftc-v-kochava-inc)。
- The Markup，[Federal Trade Commission Sanctions Location Data Broker X-Mode](https://themarkup.org/privacy/2024/01/11/federal-trade-commission-sanctions-location-data-broker-x-mode)，2024 年 1 月 11 日。
