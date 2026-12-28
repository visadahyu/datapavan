---
title: "iPhone 的 AirDrop 漏洞可让文件无需点按就被打开"
date: 2026-12-24
categories: ["flaws"]
params:
  source: "Calif"
  link: "https://calif.io/research/airdrop"
  source2: "Apple"
  link2: "https://support.apple.com/en-us/150281"
  what: "安全公司 Calif 于 12 月 24 日报告称，苹果在 12 月 21 日修复的一个漏洞，可能让附近的人通过 AirDrop（隔空投送）冒充 iPhone 的机主，使手机接收文件并在无人点按的情况下将其打开。在它的测试中，即使 AirDrop 设为只接收联系人的文件，这一手法仍然奏效。Calif 称，它随后用自己的另外三个漏洞利用程序控制了测试手机，这三个程序没有公布。修复见于 iOS 27.3.1，iPhone XS、XS Max 和 XR 则见于 iOS 18.7.13。苹果自己的公告只把这个漏洞（CVE-2026-114015）描述为网络流量可能被截取的风险。"
  why: "有害文件通常需要有人去打开。Calif 说，在这里手机会自己打开，而只接收联系人文件的设置（Contacts Only）没能阻止。更新可以堵上这个漏洞，但堵不上 Calif 所述的全部问题：如果有人已经侵入某个 Apple 账户下的一台设备，就可以复制它的 AirDrop 密钥，并向该账户的其他设备发送文件，即使那些设备都已更新。"
  disputed: "漏洞会波及 AirDrop，这是 Calif 的发现，并在它自己的手机上作了演示。The Hacker News 没有找到独立的复现，没有找到苹果对 AirDrop 相关发现的公开回应，也没有找到使用这种手法的攻击报告。控制整部手机一事，依据的是 Calif 的说法和视频：它公布的日志到文件打开处为止。"
---

## 背景

AirDrop 在彼此靠近的苹果设备之间传送文件。别人发来的文件，要等接收者点按接受（Accept）。苹果的使用手册说，登录同一 Apple 账户的设备之间传送的文件会自动接受。Calif 补充说，这样的文件还会在处理该类型文件的应用中打开。

为了弄清发送者是谁，两台设备会互相出示证书，这类似于一种数字身份证。漏洞就出在苹果软件检查证书的方式上。

## 事件经过

**证书漏洞。** 12 月 21 日，苹果发布 iOS 27.3.1，并写道，处于特权网络位置的攻击者可能能够截取流量。Calif 研究了这项修复，发现同一缺陷也影响 AirDrop：一台笔记本电脑无需拥有机主的任何密钥，就能冒充手机的机主。在它的视频中，一部运行 iOS 27.3 的 iPhone 18 Pro 在无人触碰的情况下接受并打开了一个 PDF。一部运行 iOS 27.2.1 的 iPhone 15 Pro 也是如此。一部运行 27.3.1 的手机则拒绝了伪造的身份。

**被盗的密钥。** 第二种途径不需要这个漏洞，更新也堵不上它。已经控制一台设备的人，可以复制该设备用于 AirDrop 的密钥，然后以同一账户的真实设备的身份出现。在 Calif 的测试中，一部运行 iOS 27.3.1 的手机接受并打开了以这种方式发送的 PDF。

**另一个独立的缺陷。** Calif 还提到另一个与证书检查无关的缺陷，路过的陌生人就可能加以利用，而且它在 iOS 27.3.1 上仍然有效。Calif 称正在向苹果报告，在修复之前不提供细节。

## 受影响的人群

据 Calif 所述，是运行 iOS 27.3 及更早版本、并开启了 AirDrop 的 iPhone。它在两部 iPhone 上演示了该漏洞，分别运行 27.3 和 27.2.1。攻击者必须在附近，并且需要机主 Apple 账户的两份记录。Calif 说这两份记录并非秘密：iPhone 会向存于其通讯录中的人出示它们。

苹果为 iPhone 11 及后续机型提供 iOS 27.3.1，为 iPhone XS、XS Max 和 XR 提供 iOS 18.7.13。The Hacker News 还列出了 iPad、Mac 和其他苹果设备的证书修复，但 AirDrop 测试只涉及 iPhone。

苹果的组件基于开源库 BoringSSL，该库的维护者表示，只有苹果的集成方式受到影响，使用该库的其他人无需采取任何行动。

## 个人可以做什么

- 在登录同一 Apple 账户的每台设备上安装更新，而不只是手机。Calif 说，一台薄弱的设备会危及其他设备。
- 如果某台设备无法更新，在 AirDrop 中关闭接收（Receiving Off）。Calif 说，如果密钥早先已被盗，这样做也有帮助。
- 拒绝意料之外的 AirDrop 请求，即使名称看起来很熟悉。
- “锁定模式”是 iPhone 上提供额外防护的一项设置，在 Calif 的测试中，它让手机先行询问。不过，请求看起来仍可能像是来自本人的设备或某位联系人。

## 存在争议或尚不清楚之处

苹果的公告没有提到 AirDrop。Calif 没有公开文件打开之后所用的三个漏洞利用程序，因此其他人目前还无法核实这一部分。

另一个独立的缺陷究竟能做到什么，尚不清楚。Calif 把它列为取得那两份记录的途径之一；The Hacker News 则把它理解为一种无需点按就能送达文件的途径。

## 来源

- Calif，[AirDrop Me If You Can](https://calif.io/research/airdrop)，作者 Stefan Esser，2026 年 12 月 24 日。
- Apple，[About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281)，2026 年 12 月 21 日。
- Apple，[About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283)，2026 年 12 月 21 日。
- The Hacker News，[iOS Certificate Flaw Could Let Nearby Attackers Force iPhones to Open AirDrop PDFs Without a Tap](https://thehackernews.com/2026/12/researchers-exploit-ios-certificate.html)，2026 年 12 月 25 日。
- BoringSSL，[Apple Advisory: December 21, 2026 (BoringSSL Not Affected)](https://boringssl.googlesource.com/boringssl/+/refs/heads/main/docs/advisories/2026-12-21.md)，2026 年 12 月 21 日。
- Apple，[Use AirDrop to send items to nearby Apple devices](https://support.apple.com/en-in/guide/iphone/-iphcd8b9f0af/ios)，2026 年 12 月 28 日查阅。
