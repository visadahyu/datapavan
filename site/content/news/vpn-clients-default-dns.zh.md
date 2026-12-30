---
title: "v2rayNG、NekoBox、FlClash 和 Clash Mi 默认设置为将部分 DNS 查询交给阿里巴巴或腾讯的服务器"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  head: "v2rayNG、NekoBox、FlClash、Clash Mi：部分 DNS 默认用阿里巴巴"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "GitHub 上的 v2rayNG"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan 于 12 月 19 日阅读了四款人们配合代理服务器使用的 Android 应用的公开源代码。每一款都会在手机本地、直接从用户自己的网络地址解析部分域名，而其默认设置为这些查询指定的是阿里巴巴运营的 AliDNS 或腾讯运营的 DNSPod：v2rayNG 用于其规则发往隧道之外的网站；NekoBox 用于这些网站以及它所连接的代理服务器的域名；FlClash 在配置文件没有自带 DNS 设置时都会如此；Clash Mi 则在它设定的每个 DNS 服务器列表中都如此，排在 Google 和 Cloudflare 的服务器之前。FlClash 和 Clash Mi 的内核如何使用这些列表、在手机上解析哪些域名，未经阅读核实。NekoBox 的代码仓库已归档，另外三款仍在维护。"
  why: "运营这类服务器的一方能得知这些域名和发出查询的地址，但看不到流量本身。在每款应用的设置中，您都可以把它的直连 DNS 服务器，以及 Clash Mi 和 FlClash 的 DNS 列表，换成您信任的服务器。"
  disputed: "按照 Datapavan 公布的关于应用自身行为的规则，没有询问这些开发者。Datapavan 没有在这些应用的问题跟踪系统中查找以往关于这些默认设置的讨论。"
---

## 背景

手机在连接网站之前，会向 DNS 解析器查询网站的名称，由解析器把名称转换为地址。运营该解析器的人会知道每个被查询的名称，以及发出查询的地址。人们与代理服务器一起使用的应用（通常是为了绕过审查）会在手机上自行解析一些名称，而不是通过代理服务器解析：即它们发往隧道之外的网站名称（“direct”，直连），以及它们自己的一些查询。这些查询会从用户自己的网络地址直接发往应用中设定的解析器。

## 事件经过

2026 年 12 月 19 日，Datapavan 通过 GitHub 的 API 阅读了四款此类 Android 应用在各自主分支最新提交中的公开源代码，并在最新发布版本与之不同时加以核对。其实验室也曾看到其中一项默认设置在实际使用中生效。发现如下：

- **v2rayNG**（12 月 18 日的最新代码，2.4.7 预发布版）：其“国内”解析器在设置中显示为直连 DNS，默认值为 223.5.5.5，即阿里巴巴运营的 AliDNS。它负责解析其路由规则设为直连的名称，这些查询在隧道之外发出。在默认规则集下，这些名称包括本地名称、中国公共解析器的名称以及被列为中国网站的网站；用户如果选择其他规则，或为其他网站添加直连规则，除非更改解析器，否则也会把这些名称发往同一个解析器。
- **NekoBox**（1.4.2 版，2026 年 2 月 9 日）：其直连解析器默认为通过 HTTPS 的 AliDNS，它通过这个解析器解析用户所连接的代理服务器的名称、其远程解析器的名称以及其规则设为直连的名称。在 2026 年 11 月的一次实验室运行中，观察到 NekoBox 1.4.2 自身的连接发往 223.5.5.5 的 443 端口。其代码库已归档、为只读状态，因此不能指望这一默认设置会有任何改变。
- **FlClash**（12 月 17 日，v0.9.6 版相同）：当配置文件没有自带 DNS 设置时，它会启用 DNS，并使用两个解析器：腾讯运营的通过 HTTPS 的 DNSPod，以及通过 HTTPS 的 AliDNS。如果用户开启该应用自己的 DNS 设置，其初始值同样把中国的解析器排在前面。
- **Clash Mi**（12 月 18 日，v1.0.34.2003 版相同）：默认情况下，它会用自己的 DNS 设置替换配置文件中的设置，而它的四个解析器列表都以 AliDNS（223.5.5.5）和 DNSPod（119.29.29.29）开头，排在 Google 和 Cloudflare 的解析器之前。

根据本项目关于应用自身行为的规则（ADR 0064，第 1 项决定），这一发现直接公布，事先没有询问开发者。

## 受影响的人群

在 Android 上使用这四款应用的用户。阿里巴巴或腾讯可以得知用户手机所查询的部分名称，以及用户自己的网络地址：在 v2rayNG 和 NekoBox 中，是直连网站的名称；在 NekoBox 中，无论规则如何，还包括用户所连接的代理服务器的名称。在 FlClash 和 Clash Mi 中，用于此类名称的列表由这些解析器组成，或以它们开头。这些只是名称，而不是用户流量的内容，代理服务器仍然承载规则让其转发的流量。在 v2rayNG 和 NekoBox 中，用于经代理发送的名称的解析器默认是 Cloudflare 和 Google 的解析器。

## 个人可以做什么

每款应用都有更改这些解析器的设置。本项目的发现页面建议，在每款应用的 DNS 设置中，把直连（或“国内”）解析器，以及 Clash Mi 和 FlClash 中的每个列表，设为您信任的解析器；在 FlClash 中，自带 DNS 设置的配置文件也会取代默认设置。NekoBox 已不再维护，但其设置仍可以更改直连解析器。

## 存在争议或尚不清楚之处

没有询问开发者，本项目也没有在这四款应用的问题跟踪系统中查找以往关于这些默认设置的讨论；如果开发者作出回应，将在发现页面上引用。未经核查的方面：除实验室中看到的 NekoBox 连接外，每款应用在手机上实际向这些解析器发送了什么；FlClash 和 Clash Mi 的内核如何在列表中的服务器之间进行选择，以及它在手机上还会解析哪些其他名称；其他版本；以及这些应用的衍生版本。

## 来源

- Datapavan，[v2rayNG, NekoBox, FlClash and Clash Mi: default resolvers run by Alibaba and Tencent](https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md)，2026 年 12 月 19 日。
- GitHub 上的 v2rayNG，[c149b06 提交中的 AppConfig.kt 第 158 行](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158)。
- GitHub 上的 NekoBox，[5768494 提交中的 DataStore.kt 第 117 行](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/database/DataStore.kt#L117)。
- GitHub 上的 FlClash，[75e06da 提交中的 clash_config.dart 第 22 至 33 行](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L22-L33)。
- GitHub 上的 Clash Mi，[f97cecd 提交中的 clash_setting_manager.dart 第 178 至 225 行](https://github.com/KaringX/clashmi/blob/f97cecd716e975245c5945cb61d29ed92b17c31d/lib/app/modules/clash_setting_manager.dart#L178-L225)。
- Datapavan，[ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md)，2026 年 12 月 19 日。
