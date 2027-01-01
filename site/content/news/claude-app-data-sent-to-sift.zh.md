---
title: "Anthropic 称，Claude 曾把聊天标题和部分手机的位置发送给一家反欺诈公司"
date: 2027-01-01
categories: ["data"]
params:
  head: "Claude：聊天标题和部分手机的位置曾被发送给 Sift"
  source: "Anthropic"
  link: "https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html"
  what: "AI 助手 Claude 的开发商 Anthropic 说，它无意中把聊天、项目和 Artifacts 的标题发送给了 Sift，这是它用来识别虚假账户和欺诈的一家公司。在它称为有限的一些情况下，如果用户曾允许 Claude 手机应用访问位置，Sift 还可能收集了手机的位置。这些标题是在 2024 年 6 月至 2026 年 12 月之间的不同时段，从网页版和桌面版发出的。Anthropic 说，完整的对话没有被共享，Sift 正与它合作删除这些数据。几天前，它终止了桌面应用中一项隐藏的设备检查，并表示其手机应用中也有用于类似检查的代码。"
  why: "聊天标题通常是聊天内容的简短概括，也可能逐字重复用户输入的文字。在手机上，要紧的是位置：给予一个应用的访问权限，也可能被代码内置于其中的另一家公司利用。Anthropic 说，涉及的是 2025 年 9 月至 2026 年 7 月之间发布的应用版本，并请 iOS 和 Android 用户确保使用 1.260709 或更高版本。"
  disputed: "此事出于无意、没有发送完整对话、数据正在删除，这些都只是 Anthropic 自己的说法。它没有说明涉及多少人，也没有说明位置有多精确。关于设备检查，批评者指责该公司淡化其代码的能力。检查过 Mac 版本的安全研究员 Patrick Wardle 则表示，就他在 macOS 上能够核实的内容而言，不会把这项检查称为“传统意义上的”间谍软件，并认为 Anthropic 的解释说得通。"
---

## 背景

Anthropic 说，它发现被批量开设并转卖的虚假账户有所增加，买家中也有被它封禁的人。为识别这类账户，它使用外部公司 Sift 的服务。Artifacts 是 Claude 在聊天中制作的文档和小型应用。

## 事件经过

12 月 27 日，一位使用 WildVariable01 这一名字的开发者撰文，介绍了 Claude Desktop 中一个会检查电脑的隐藏模块。Anthropic 证实了这项检查，并将其终止。随后人们继续查找，在桌面版和网页版中发现了 Sift 的代码。后来，Anthropic 发布了一个页面，说明它向 Sift 发送了什么。

**在手机上：**

- 位置。如果用户曾允许 Claude 应用访问位置，Sift 可能收集了设备的位置。
- 设备检查。Anthropic 说，其 iOS 和 Android 应用中含有“与类似测试有关”的代码。该代码已关闭，收集的数据正在删除，今后的更新会移除这些代码。

**在网页和桌面上：**

- 聊天、项目和 Artifacts 的标题。
- 页面地址。如果有人通过已预先填好问题的链接打开 Claude，地址中可能包含该问题。
- 设备检查。据 Anthropic 称，这项检查于 12 月 15 日至 27 日在桌面应用中运行，涉及不到 10% 的 Free、Pro、Max 和 Ultra 账户。它收集了硬件、系统和网络的详细信息，是否在使用 VPN 或代理，以及设备标识符。据 Anthropic 称，这些标识符在发送之前已在电脑上经过哈希处理，也就是转换成打乱的代码；例外的是由该应用自己创建的一个密钥，它在存储之前经过哈希处理。Anthropic 说，该测试没有读取聊天或文档。

研究员 Lukasz Olejnik 说，桌面应用和网站中的 Sift 代码会发送账户 ID 和近 80 项设备信息。他说，这段代码从 Anthropic 的地址加载，因此拦截工具可能察觉不到数据流向了另一家公司。

The Hacker News 还报道了第二项检查，它用于收集 23 项浏览器和设备信息。此后它已从 Claude Desktop 中移除。

## 受影响的人群

就位置而言：曾允许 iOS 或 Android 上的 Claude 应用访问位置的人，涉及 2025 年 9 月至 2026 年 7 月之间发布的版本。就标题而言：在网页和桌面应用中使用 Claude 的人，不论何种方案（2024 年 6 月至 2026 年 12 月）；在网页（2026 年 1 月至 5 月）和桌面应用（2026 年 1 月至 12 月）中使用 Claude Code 的人；以及在网页和桌面应用中使用 Claude Duet 的人（2026 年 9 月至 12 月）。Anthropic 的清单在这一项中没有提到任何手机应用。清单排除了 API 和终端中的 Claude Code 等。

## 个人可以做什么

- 在手机上，把 Claude 更新到 1.260709 或更高版本，并安装即将推出的、会移除设备检查代码的更新。
- 在手机设置中查看 Claude 是否有位置访问权限，如果不需要就收回。Anthropic 说，手机应用的访问权限就在那里管理。
- 在网页上，刷新已打开的标签页。在电脑上，更新并重新启动 Claude Desktop。

关于设备检查，Anthropic 说，任何人都无需为删除数据做什么，它只保留法律要求保留的部分。

## 存在争议或尚不清楚之处

Anthropic 没有说明手机应用中的检查收集了什么、何时收集、涉及多少人。本文所参考的外部分析针对的是桌面版和网页版。Anthropic 说，它仍在调查有哪些内容流向了 Sift，并在审查它与其他公司共享的数据。它还说，Sift 已向它保证，不会用这些标题训练 Sift 的模型。各个来源中都没有 Sift 的声明。

Anthropic 自己也说，设备检查的代码“超出了测试所需的范围”，本可以访问它并未收集的数据。WildVariable01 在对 Windows 版本的离线测试中统计到 153 次系统查询。CyberInsider 写道，这些查询还涉及本地用户名，以及键盘和鼠标活动的次数。

密码学家 Nadim Kobeissi 指责 Anthropic 淡化自己的责任，AI 研究员 Delip Rao 则说它已成为“一家大规模监控公司”。Anthropic 说，它的目的是阻止批量制造虚假账户，今后会设法让此类测试更加透明。

Datapavan 的开发借助了 Claude，本文的初稿也是用它撰写的。

## 来源

- Anthropic，[Chat titles and location data erroneously shared with our fraud prevention provider](https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider)，2027 年 1 月 1 日最后修改。
- The Hacker News，[Anthropic Removes Hidden Claude Desktop Fingerprinting Module, Disables Similar Android and iOS Code](https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html)，2026 年 12 月 29 日，此后有更新。
- Anthropic，[Removing a fraud prevention test from Claude](https://support.claude.com/en/articles/19289096-removing-a-fraud-prevention-test-from-claude)，2026 年 12 月 29 日最后修改。
- CyberInsider，[Anthropic rolls back Claude fingerprinting, pledges to delete user data](https://cyberinsider.com/anthropic-removes-claude-desktop-device-fingerprinting/)，2026 年 12 月 29 日。
- Anthropic，[Does Claude use my location?](https://privacy.claude.com/en/articles/11186740-does-claude-use-my-location)，2027 年 1 月 1 日查阅。
