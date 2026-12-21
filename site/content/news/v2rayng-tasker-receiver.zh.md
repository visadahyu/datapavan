---
title: "v2rayNG 的代码仍让手机上的任何应用都能停止或启动它的 VPN，其开发者此前拒绝了一项修复提议"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "GitHub 上的 v2rayNG"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "v2rayNG 为自动化应用 Tasker 准备的接收器对手机上的所有应用开放，且不要求任何权限，因此按其代码，任何已安装的应用都能关闭或开启 v2rayNG 的 VPN。Datapavan 于 12 月 19 日阅读了开发者公开的源代码：最新代码，即 12 月 18 日的 2.4.7 预发布版，以及最新正式版 2.3.15，都仍然保留着它。一个本可让用户选择哪些应用能控制它的拉取请求于 9 月提出，并于 11 月 28 日未经合并即被关闭。"
  why: "如果其他应用关闭了 VPN，您的应用就会在没有 VPN 的情况下联网，除非开启了 Android 的“屏蔽未使用 VPN 的所有连接”。用户能做的是为 v2rayNG 开启“始终开启的 VPN”和这一设置，并且只从可信来源安装应用。这一影响是从代码中读出的，并未在手机上测试。"
  disputed: "开发者 2dust 在 9 月回复说，这一改动会增加不必要的限制，使用自动化的用户很少，而不了解它的用户将无法使用。拉取请求的作者援引一份未披露来源的保密报告称，俄罗斯有两款与政府相关的应用已经在使用停止命令；Datapavan 没有看到相关证据。"
---
