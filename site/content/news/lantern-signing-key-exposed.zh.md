---
title: "Lantern VPN：Android 应用的签名密钥泄露"
date: 2026-12-23
categories: ["vpns", "flaws"]
params:
  source: "Lantern (GitHub)"
  link: "https://github.com/getlantern/lantern/pull/9435"
  source2: "Privacy Affairs"
  link2: "https://www.privacyaffairs.com/lantern-vpn-data-breach/"
  what: "Lantern 是一款用于绕过网络审查的 VPN。其开发者自己在 GitHub 上的记录显示，为它的 Android 应用签名的密钥在 12 月的一次入侵中泄露。Privacy Affairs 和 The Hacker News 都没有发现有人用它制作假冒 Lantern 的迹象。新的 Android 密钥迄今只用于上传到 Google Play 的文件。供直接下载的 APK 文件目前仍使用泄露的密钥，因为已安装的应用必须先学会接受另一把密钥。据称用户的电子邮件地址也被复制，但这一说法依据的是一名论坛用户对 Lantern 一封邮件的概述，Privacy Affairs 转述了它，但没有见过邮件本身。"
  why: "只有当更新与已安装的应用使用同一把密钥签名时，Android 才会接受更新。持有泄露密钥的人可以签出一个假冒的 Lantern；如果手机上的 Lantern 是用这把密钥签名的，手机就会把它当成真正的更新。在 Lantern 换用新密钥之前，签名相符说明不了多少问题，重要的是文件从哪里来。"
  disputed: "The Hacker News 写道，截至 12 月 29 日，Lantern 没有就此事发布公开报告。入侵者是谁，尚不清楚。一名开发者的记录说，Lantern 存放下载文件的存储空间在 12 月 19 日之前似乎任何人都可以写入；目前没有发现被改动的文件，对那段时间所提供文件的检查列在开发者的待办清单上。"
---

## 背景

Lantern 的代码在 GitHub 上公开开发，因此入侵后的善后工作可以在那里看到。

Android 应用的开发者用一把保密的密钥为每个版本签名。收到更新时，手机会把它的签名与已安装应用的签名作比较，两者不符就拒绝更新。

## 事件经过

**入侵。** 12 月 21 日的一条记录说，一名攻击者当月读取了 Lantern 存放机密信息的存储库。其中有用于 Linux 软件包的密钥，该密钥已于 12 月 21 日更换。

**Android 密钥。** 12 月 23 日，一名开发者写道，Android 的发布密钥也已泄露。从那天起，Google Play 只接受 Lantern 用新密钥签名上传的文件。The Hacker News 指出，这一变更只涉及这些上传的文件。供直接下载的 APK 仍用泄露的密钥签名：应用内的更新程序会拒绝其他任何密钥，突然更换会使这些用户无法再获得更新。记录说，改用新密钥需要单独的一步。Privacy Affairs 和 The Hacker News 检查了 12 月 27 日的测试版，它仍带有旧签名。

**下载存储空间。** 另一条记录说，存放 Lantern 安装程序的在线存储空间在 12 月 19 日之前似乎任何人都可以写入。当天，一个没有登录的人关闭了这一写入权限。记录没有把此事与入侵联系起来。12 月 28 日，Privacy Affairs 把 Lantern 网站上现有的八个安装程序与 GitHub 上的副本作了比较，发现它们完全相同。它补充说，这无法说明该存储空间此前提供过什么。

**用户数据。** 据该论坛用户的概述，攻击者于 12 月 15 日和 16 日通过一名员工的电脑进入，Lantern 在 12 月 18 日发现。据称被复制的有电子邮件地址、账户 ID、订阅状态、语言设置以及首次和最近一次使用的日期。概述没有提到被复制的数据中有密码、付款信息或浏览记录。

## 受影响的人群

在 Android 上装有 Lantern 的人，下面的建议适用于他们所有人。根据 Lantern 的记录，供直接下载的 APK（人们从 Lantern 网站或 GitHub 获取并自行安装）仍使用泄露的密钥。The Hacker News 在这些记录中没有找到 Windows、macOS 或 iOS 签名密钥泄露的说法。

如果该概述属实，向 Lantern 提供过电子邮件地址的人也受影响。Privacy Affairs 写道，免费版无需账户即可使用。

## 个人可以做什么

Privacy Affairs 给出以下建议，The Hacker News 在前两点上说法相同：

- 只从官方渠道获取 Lantern 及其更新：Google Play、lantern.io 或 Lantern 的 GitHub 页面。
- 不要安装来自聊天、电子邮件或文件分享网站的 Lantern APK，即使手机把它当作更新接受。
- 不要点击有关 Lantern 的邮件中的链接。据该概述，真正的邮件不含任何链接，Lantern 也从不通过邮件索要密码或付款信息。
- 如果与 Lantern 扯上关系会带来危险，可以删除它的邮件，包括关于这次入侵的通知，并清空回收站。据称这是 Lantern 自己的建议。如果有人翻查邮箱或手机，这样做有帮助，但不会把任何人从已被复制的名单中去掉。

比较签名的检查，包括 Datapavan 的在内，无法仅凭密钥把用这把密钥签名的假冒应用与真正的应用区分开来。

## 存在争议或尚不清楚之处

用户数据库中被拿走了什么，只能从该论坛用户的概述中得知，概述没有给出受影响的人数。Privacy Affairs 说，没有证据表明有政府掌握了这份名单。

Lantern 是否检查过较早的下载文件，尚不清楚。Privacy Affairs 没有听说有被改动的副本。对于风险较高、并在 12 月 19 日之前从 Lantern 网站安装过它的人，它建议先使用别的工具，直到 Lantern 对此作出说明。

## 来源

- Lantern，[android: sign the Play bundle with the new upload key](https://github.com/getlantern/lantern/pull/9435)，2026 年 12 月 23 日。
- Privacy Affairs，[Lantern VPN Breach: App Signing Key Exposed, Users Told Emails Were Taken](https://www.privacyaffairs.com/lantern-vpn-data-breach/)，2026 年 12 月 28 日。
- The Hacker News，[Lantern VPN Breach Exposed Android and Linux Signing Keys, Direct APK Downloads Still Use One](https://thehackernews.com/2026/12/lantern-vpn-breach-exposed-android-and.html)，2026 年 12 月 29 日。
- Lantern，[ci: publish releases to S3 via a GitHub OIDC role](https://github.com/getlantern/lantern/pull/9430)，2026 年 12 月 21 日。
- Lantern，[feat: ship the apt keyring with the old and new repo signing keys](https://github.com/getlantern/lantern-server-manager/pull/37) 和 [feat: trust only the new repo signing key](https://github.com/getlantern/lantern-server-manager/pull/38)，2026 年 12 月 21 日。
- Android Developers，[Sign your app](https://developer.android.com/studio/publish/app-signing)，2026 年 12 月 30 日查阅。
