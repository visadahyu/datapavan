---
title: "哪款 Android 隐私工具能做什么？"
description: "Datapavan、TrackerControl、PCAPdroid、εxodus、NetGuard、RethinkDNS 对比：各能显示、拦截什么，费用如何，何时更该选别的。"
wide: true
---

有六款开源工具可以显示 Android 手机上的应用在做什么，每一款负责其中不同的部分。本页把它们并排放在一起。**其中的 Datapavan 是我们自己开发的，阅读时请考虑到这一点。** 关于其他工具的内容，来自其开发者自己的页面和公开的代码，这些资料于 2026 年 12 月 23 日读过两遍，链接见下文。如果某一行有误或已过时，请[告诉我们](https://github.com/visadahyu/datapavan/issues)，我们会更正。

## 该选哪一款

- **想看您的应用联系了哪些跟踪公司，并以简单的方式拦截它们：** TrackerControl，从 F-Droid 或 GitHub 获取。
- **想查看流量本身，** 逐个连接地看，或保存下来研究：PCAPdroid。
- **想在安装应用之前先查一查它：** εxodus 的报告，用浏览器即可查看。
- **想切断某个应用的网络：** NetGuard。
- **想在一个应用里获得最多功能**（带拦截列表的加密 DNS、防火墙和 WireGuard）：RethinkDNS。
- **想看每个应用能访问什么、发送了多少数据，以及 Datapavan 认识的 VPN 应用是否带有官方密钥，并被引导到可以加以限制的设置，而且所用的应用自身不联网：** Datapavan Basic。
- **想看您的应用连接到哪里，同时让您的绕过网络限制的工具以代理模式继续并行运行：** Datapavan Advanced。它本身就是 VPN，所以当您开启 Datapavan Advanced 时，以 VPN 方式运行的工具会停止运行。

您可以使用不止一款。同一时间只有一个应用能占用 Android 的 VPN 通道，但 Datapavan Basic 和 εxodus 的报告都不使用它。

## Datapavan 的不足之处

Datapavan 是六款中最年轻的。两个版本都是预览版：本项目以外还没有人审查过它们的代码或安全性。它由一个人维护。它目前既不在 Google Play 上，也不在 F-Droid 上。它只在三星手机和 Android 模拟器上测试过。Datapavan Advanced 0.2.2 修复了 0.2.1 的五个弱点，其中一些没有完全修复：如果您使用的是该版本，请更新。[更新日志](https://github.com/visadahyu/datapavan/blob/main/CHANGELOG.md)的“Security”一节说明了哪些部分仍未解决。此后我们又发现了 0.2.2 仍有的两个缺陷，写在同一处的“Known”一节：当它的 VPN 重新建立时（例如您把某个应用排除在外时），应用当时正在下载的内容可能有一部分绕过 VPN，而且这样的下载可能就此卡住，不再继续。下一个版本会修复这两点。Datapavan Advanced 只拦截已知跟踪器的主机，除此之外什么都不拦截：不能按应用拦截，也不能使用您自己的列表。如果您需要这些功能，请选择其他几款中的一款。

## 并排比较

| | Datapavan Basic | Datapavan Advanced | TrackerControl | PCAPdroid | εxodus | NetGuard | RethinkDNS |
|---|---|---|---|---|---|---|---|
| 读取应用代码以查找跟踪器 | 在手机上 | 在手机上 | 在手机上 | 否 | 在它的服务器上；其应用会获取报告 | 否 | 否 |
| 显示每个应用发送了多少数据 | 是，来自 Android 的统计 | 是 | 否 | 是，在抓取流量期间 | 否 | 是（需您开启） | 是 |
| 显示每个应用连接到哪里 | 否 | 是 | 是，显示跟踪公司；如果您开启日志，则显示所有主机 | 是，在抓取流量期间 | 否 | 是（需您开启）；完整日志需付费 | 是 |
| 拦截 | 否 | 已知跟踪器（需您开启） | 按列表拦截跟踪器，或切断某个应用的全部网络；Google Play 版拦截得较少 | 付费：按应用、域名或地址拦截，以及拦截恶意主机 | 否 | 按应用；按地址需付费；按主机列表，但 Google Play 版不提供 | 按应用、域名或地址，以及按列表；在 Google Play 版中，列表只能通过它的 DNS 服务器使用 |
| 解密流量 | 从不 | 从不 | 否 | 是，需要附加组件和证书；对大多数应用还必须有 root | 否 | 否 | 未说明 |
| 检查 VPN 应用是否为正版 | 是，针对它认识的应用 | 是，针对它认识的应用 | 否 | 否 | 否 | 否 | 否 |
| 使用 Android 的 VPN 通道 | 否 | 是 | 是 | 是，但有 root 时不使用 | 否 | 是 | 是 |
| 可与其他 VPN 或代理工具并行 | 是 | 代理模式下的工具；或自带的 WireGuard | 自带的 WireGuard，或用于 TCP 的 SOCKS5 代理 | 有 root 时可以；没有 root 时，用于 TCP 的 SOCKS5 代理 | 是 | 用于 TCP 的 SOCKS5 代理 | 自带的 WireGuard，可同时使用多个；SOCKS5 和 HTTP 代理 |
| 拥有互联网权限 | 否 | 是 | 是 | 是 | 是 | 是 | 是 |
| 默认设置下它自己发送什么 | 无 | 您的应用查询的名称，发给您可以更换的 DNS 服务器；只要有加密方式响应，就会加密；它的 VPN 每次启动时，还会请求一个密钥，这会让其中一台服务器看到您的地址，但看不到任何名称 | 不发送任何关于您的应用的内容；会获取它的跟踪器列表 | 无 | 您已安装应用的列表，在您同意之后 | 不发送任何关于您的应用的内容 | 您的应用查询的名称，经加密后发给您可以更换的 DNS 服务器；它的设置中还列出了其他内容 |
| 在手机上保留历史记录 | 记录您所做的更改，从不记录连接 | 记录您所做的更改；仅在您开启后才记录连接 | 记录联系过的跟踪器，直到您清除 | 只保留您保存的内容 | 最近的报告 | 需您开启 | 是，保留七天，除非您更改 |
| 需要 root | 否 | 否 | 否 | 否；有 root 时功能更多 | 否 | 否 | 否 |
| 价格 | 免费 | 免费 | 免费 | 免费；防火墙、恶意软件检测和一种文件格式需付费 | 免费 | 免费；完整日志、按地址设置的规则和其他附加功能需付费 | 免费；它自己的 VPN 服务需付费 |
| 许可证 | Apache 2.0 | Apache 2.0 | GPL 3 | GPL 3 或更高版本 | GPL 3 | GPL 3 或更高版本 | Apache 2.0 |
| 从哪里获取 | 它的网站、GitHub | 它的网站、GitHub | F-Droid、IzzyOnDroid、GitHub；Google Play 上为精简版 | Google Play、F-Droid、GitHub | Google Play、F-Droid、GitHub；报告在网页上 | GitHub、F-Droid；Google Play 上为精简版 | F-Droid、GitHub、它的网站；Google Play 上为精简版 |
| 最低 Android 版本 | 10 | 10 | 6 | 6 | 7 | 6 | 6 |
| 首次发布 | 2026 | 2026 | 2019 | 2019 | 2018 | 2015 | 2020 |
| 由他人进行的安全审查 | 尚无 | 尚无 | 未找到 | 未找到 | 未找到 | 未找到 | 尚无（据其常见问题页面） |
| 所阅读的版本 | 0.2.2 | 0.2.2 | 2026.11.01 | 2.0.5 | 3.4.1 | 2.337 | 0.5.8 |

“默认设置”是指刚安装好时所具有的设置。“未找到”是指我们在开发者自己的页面上没有发现任何提及此类审查的内容，并不是说没有。另有两个应用检查签名密钥，除此之外功能很少：[Verified Apps](https://github.com/privacyguides/verified-apps-android) 和 [AppVerifier](https://github.com/soupslurpr/AppVerifier)；Datapavan 认识的证书[列在单独的页面上](../genuine-vpn/)。

## 逐一介绍其他工具

**TrackerControl** 读取您的应用的代码以查找已知跟踪器，并显示每个应用联系了哪些跟踪公司，以及它们在哪些国家。Google Play 上的版本 TrackerControl Slim 的分析能力相同，但只拦截一份列表（DuckDuckGo 的列表）标为可以安全拦截的内容，所以请选用 F-Droid 或 GitHub 上的版本。它在设计上就不解密流量。（[源代码和 README](https://github.com/TrackerControl/tracker-control-android)、[F-Droid](https://f-droid.org/en/packages/net.kollnig.missioncontrol.fdroid/)）

**PCAPdroid** 对单个连接显示的信息最多，还能把流量保存成 Wireshark 等工具可以读取的文件。它是六款中唯一提供解密流量功能的，面向测试应用的人：这需要一个附加组件和一个证书，对大多数应用还需要已 root 的手机。有 root 时，它还能与另一个 VPN 并行运行。（[README](https://github.com/emanuele-f/PCAPdroid)、[用户指南](https://emanuele-f.github.io/PCAPdroid/)）

**εxodus** 是一家非营利组织的网站，它在自己的服务器上读取应用的代码，并公布发现的内容。TrackerControl 和 Datapavan 都使用它的跟踪器列表。它的 Android 应用不在手机上读取任何代码：在您同意之后，它会把您已安装应用的列表发送到服务器，并显示那里已有的报告，这些报告有时针对的是与您所用不同的版本。（[报告](https://reports.exodus-privacy.eu.org/)、[应用](https://github.com/Exodus-Privacy/exodus-android-app)）

**NetGuard** 是其中最早的，是一款针对每个应用的防火墙，其规则可以取决于 WLAN、移动数据以及屏幕是否亮起。拦截应用是免费的。Google Play 版没有它的主机拦截列表。（[README](https://github.com/M66B/NetGuard)、[常见问题](https://github.com/M66B/NetGuard/blob/master/FAQ.md)）

**RethinkDNS** 在一个应用里做的事最多：加密 DNS、拦截列表、针对应用、域名和地址的防火墙，以及可同时使用的多条 WireGuard 隧道。Google Play 版在手机上没有拦截列表。它的设置中有一些开关，控制它还会向服务器查询哪些内容，例如网站图标以及某个地址由谁运营。（[README](https://github.com/celzero/rethink-app)、[常见问题](https://rethinkdns.com/faq)）

还有其他好用的工具。本页只介绍能显示您的应用在做什么的开源工具；[主页](../)则按类型比较，其中包括 DuckDuckGo App Tracking Protection 和 AdGuard。
