---
title: "WhatsApp 修复三个漏洞；其中 Android 应用的一个可能被用于诈骗消息"
date: 2026-11-20
categories: ["flaws"]
params:
  head: "WhatsApp 修复三个漏洞，其一可能已被用于诈骗"
  source: "WhatsApp"
  link: "https://www.whatsapp.com/security/advisories/2026"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html"
  what: "WhatsApp 11 月的安全公告列出三个漏洞。在 2.26.17.4 之前的 WhatsApp 和 WhatsApp Business Android 版中，一条经过构造的广告回复消息只要在聊天中显示，就可能让手机从攻击者的服务器加载媒体，从而暴露其 IP 地址。另一个 Android 漏洞已在 2.26.35.74 中修复，它可让来自非官方客户端的构造消息在被点按后删除本地 WhatsApp 文件。第三个漏洞涉及应用如何验证 Meta AI 的服务器。"
  why: "WhatsApp 描述第一个漏洞在消息于聊天中显示时即起作用，并未提到需要点按。美国网络安全和基础设施安全局（CISA）于 12 月 9 日将其列入已被利用漏洞清单，WhatsApp 建议保持应用更新。"
  disputed: "WhatsApp 自己的措辞较为保留：该漏洞可能曾与垃圾消息一起被滥用。一位发言人表示，他们认为有诈骗者利用它让诈骗消息显得更可信，但没有说明针对了多少人、是否得逞。WhatsApp 称未发现另外两个漏洞被利用的迹象。"
---

## 背景

WhatsApp 会发布安全公告，按 CVE 编号列出已修复的漏洞及受影响的应用版本。“Click to WhatsApp”广告让企业可以从广告直接与某人开始聊天；对这类广告的回复会出现在一个聊天会话中。IP 地址可能暴露一个人的大致位置和所用网络。

## 事件经过

WhatsApp 2026 年安全公告页面在“November Update”下列出了三个漏洞；该页面没有注明具体日期，The Hacker News 于 2026 年 11 月 20 日报道了这些漏洞。

- **CVE-2026-23871。** 在 2.26.17.4 之前的 Android 版 WhatsApp 和 Android 版 WhatsApp Business 中，广告回复链接未经完整检查。如果攻击者在一条特制的 Click to WhatsApp 广告回复消息于聊天中被处理和显示时，从其控制的服务器发送媒体，目标的手机就可能向攻击者暴露其 IP 地址。该漏洞由 WhatsApp 自己的安全团队发现。The Hacker News 给出的 CVSS 评分为 3.5。
- **CVE-2026-102769。** 在 2.26.35.74 之前的 Android 版 WhatsApp 中，点按一条从非官方客户端发来的特制“订单详情”消息，可能触发 SQL 注入，删除存储在手机上的 WhatsApp 文件。如果消息到达时用户在线，它还可能通过时间侧信道泄露关于聊天数据库的一个比特的信息。该漏洞由一名外部研究人员通过 Meta 的漏洞赏金计划报告。
- **CVE-2026-44908。** 这些应用未能正确检查 Meta AI 机密计算服务器验证器中的证书链，因此 Meta 基础设施内部的人本可以绕过硬件信任根。受影响的有 2.26.24.72 之前的 iOS 版 WhatsApp、2.26.23.72 之前的 iOS 版 WhatsApp Business 和 Mac 版 WhatsApp、2.26.23.74 之前的 Android 版 WhatsApp，以及 2.26.23.70 之前的 Android 版 WhatsApp Business。该漏洞由 Meta 内部研究人员发现。

2026 年 12 月 9 日，美国网络安全和基础设施安全局（CISA）将 CVE-2026-23871 加入其已知被利用漏洞目录，并给美国联邦民事机构规定了 12 月 23 日的修复期限。

## 受影响的人群

就前两个漏洞而言，是 Android 上版本低于上述修复版本的 WhatsApp 和 WhatsApp Business 用户；就第三个漏洞而言，是 iOS、Mac 和 Android 上版本低于所列版本的 WhatsApp 用户。

## 个人可以做什么

WhatsApp 建议用户保持应用和设备为最新版本。在 Android 上，广告回复漏洞已在 2.26.17.4 版中修复，“订单详情”漏洞已在 2.26.35.74 版中修复。WhatsApp 对广告回复漏洞的描述称，该漏洞在消息于聊天中被处理和显示时即起作用，并没有提到需要点按。

## 存在争议或尚不清楚之处

WhatsApp 对广告回复漏洞的措辞较为谨慎：它“可能被与特定垃圾消息结合滥用”。一位发言人对 The Hacker News 表示，该漏洞是在打击一场诈骗活动时发现的，“我们认为一名诈骗者利用它让其诈骗消息显得更可信”。WhatsApp 没有说明这类活动的规模，也没有说明其是否得逞。关于“订单详情”漏洞，WhatsApp 表示没有看到在野外被利用的证据。关于 Meta AI 漏洞，它表示任何伪造的证书都必须先发布到一个第三方透明度账本中，而该账本证实没有发生利用。

## 来源

- WhatsApp，[WhatsApp Security Advisories 2026](https://www.whatsapp.com/security/advisories/2026)，November Update。
- The Hacker News，[WhatsApp Patches 3 Security Flaws, Including Android Bug Suspected of Use in Scams](https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html)，2026 年 11 月 20 日，2026 年 12 月 9 日之后更新。
