---
title: "Google Messages 曾可通过 RCS 被用来运行攻击者的代码，无需任何点按；Google 已封堵入口"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "Google Messages 的 RCS 漏洞：无需点按即可运行代码"
  source: "Tower of Hanoi"
  link: "https://towerofhanoi.it/writeups/google-messages-rcs-rce/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html"
  what: "12 月 21 日，安全研究员 Gabriele Digregorio 公布了一种攻击：通过短信的后继标准 RCS 发送的消息，可以在 Android 手机上的 Google Messages 内运行代码，机主无需点按或打开任何东西。该应用按发送者给出的名称保存收到的文件，却不检查文件是否仍在附件文件夹内。发送者因此可以把文件放到应用私有存储的其他位置，之后由应用自己的垃圾信息检查功能加载。他在一部 Pixel 9 Pro XL 上编写并测试了这一攻击，并于 2026 年 9 月 2 日报告给 Google。"
  why: "Google Messages 默认在后台下载 RCS 附件，因此文件可能在聊天被打开之前就已送达。根据这位研究员对后续构建的分析，Google 已经封堵了入口，并让应用拒绝攻击所依赖的两类文件。修复随应用本身提供，而不是随 Android 安全更新提供，因此 The Hacker News 称，要获得修复，唯一的办法是通过 Play 商店让 Google Messages 保持最新。"
  disputed: "两个来源都没有报告任何使用这种方法的真实攻击。研究员说，最后一步并非每次都成功，而且底层漏洞中有两个仍在应用里；不过 The Hacker News 指出，他的攻击只能通过现已关闭的入口触及它们。哪个版本带来了哪项修复，是他自己推断还原的；他说 Google 没有回答这个问题，也没有回答这些漏洞会对应哪些 CVE 编号。"
---

## 背景

RCS 是一种旨在取代短信和彩信的消息标准，支持群聊、已读回执和文件分享。在手机和网络支持的情况下，Google Messages 会自动启用它。该应用还会在手机上检查消息和号码是否属于垃圾信息，所用的小程序和模型与应用本身分开下载。

零点击攻击是指不需要目标进行任何点按或回复的攻击。

## 事件经过

2026 年 12 月 21 日，Gabriele Digregorio 在 Tower of Hanoi 的网站上公布了细节。这一攻击把几处弱点串联起来：

1. 攻击者通过 RCS 发送名称中含有路径字符的文件。Google Messages 原样使用这些名称，把文件写到附件文件夹之外，即其私有存储的其他位置。
2. 其中两个文件伪装成设置的备份副本，而这些设置告诉应用该加载哪些垃圾信息检查组件。Android 下次重新启动该应用时，伪造的设置就会取代真正的设置。
3. 一条来自非联系人号码的普通文字消息会启动垃圾信息检查，而检查会加载事先放入的文件。
4. 首先，一段小脚本在应用内置的解释器中运行。随后，处理模型的代码中的一个内存漏洞让攻击者自己的程序得以在 Google Messages 内运行。

最后一步取决于当时内存的布局，因此可能失败。不过，放入的文件在应用崩溃后仍会保留，只要再发一条普通消息就能重试。研究员的文章说，要清除这些文件，必须清除该应用的数据。

这种特制名称无法从 Google Messages 应用本身发出，因为应用会去掉路径字符。研究员使用一个可用的 RCS 账号，直接通过 Google 的 RCS 服务发送了这些文件。

他于 2026 年 9 月 2 日报告了这一攻击。Google 于 9 月 23 日接受报告，并于 11 月 19 日因其新颖性发放了 5000 美元奖金。他说，Google 还告诉他，已因这份报告移除了该脚本解释器。

## 受影响的人群

完整的攻击只针对一种组合编写和测试：运行 Android 17、安全补丁为 2026 年 8 月 5 日、装有 2026 年 8 月下旬 Google Messages 构建的 Pixel 9 Pro XL。研究员还通过阅读代码，在面向 Wear OS 手表的一个 Google Messages 构建中发现了第一个漏洞，但没有在那里尝试其余步骤。攻击止于 Google Messages 进程之内；文章没有展示更进一步的步骤。

## 个人可以做什么

通过 Play 商店让 Google Messages 保持最新。The Hacker News 称，开启了自动更新的手机应该已经有了这些修复，而 Android 安全更新并不会带来它们。

据研究员介绍，对文件名的检查最初由 Google 在服务器端控制的开关决定是否启用，后来才成为固定功能。对于已修复的构建，他只给出了内部版本代码：328483063 对应固定启用的检查，329290063 对应拒绝那两类文件的构建。

## 存在争议或尚不清楚之处

两个来源都没有报告针对真实个人的攻击。研究员借助一个 AI 模型比较了 47 个公开构建，并称由此得出的时间线只是尽力而为的还原；他说，当他询问哪些版本包含修复时，Google 没有答复。他还说，第二个文件路径漏洞和那个内存漏洞仍留在应用中。The Hacker News 补充说，攻击只能通过第一个漏洞触及这两者，而第一个漏洞已经修复。

据 The Hacker News 报道，目前没有分配任何 CVE 编号。研究员暂时没有公开攻击代码，打算在未来几周内发布。两个来源都没有 Google 的声明。

## 来源

- Tower of Hanoi，[From RCS Path Traversal to Zero-Click RCE in Google Messages](https://towerofhanoi.it/writeups/google-messages-rcs-rce/)，作者 Gabriele Digregorio，2026 年 12 月 21 日。
- The Hacker News，[Researcher Chains RCS Attachment Flaw to Zero-Click Code Execution in Google Messages](https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html)，2026 年 12 月 21 日。
