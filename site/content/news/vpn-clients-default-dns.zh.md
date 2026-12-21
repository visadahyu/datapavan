---
title: "v2rayNG、NekoBox、FlClash 和 Clash Mi 默认设置为将部分 DNS 查询交给阿里巴巴或腾讯的服务器"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "GitHub 上的 v2rayNG"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan 于 12 月 19 日阅读了四款人们配合代理服务器使用的 Android 应用的公开源代码。每一款都会在手机本地、直接从用户自己的网络地址解析部分域名，而其默认设置为这些查询指定的是阿里巴巴运营的 AliDNS 或腾讯运营的 DNSPod：v2rayNG 用于其规则发往隧道之外的网站；NekoBox 用于这些网站以及它所连接的代理服务器的域名；FlClash 在配置文件没有自带 DNS 设置时都会如此；Clash Mi 则在它设定的每个 DNS 服务器列表中都如此，排在 Google 和 Cloudflare 的服务器之前。FlClash 和 Clash Mi 的内核如何使用这些列表、在手机上解析哪些域名，未经阅读核实。NekoBox 的代码仓库已归档，另外三款仍在维护。"
  why: "运营这类服务器的一方能得知这些域名和发出查询的地址，但看不到流量本身。在每款应用的设置中，您都可以把它的直连 DNS 服务器，以及 Clash Mi 和 FlClash 的 DNS 列表，换成您信任的服务器。"
  disputed: "按照 Datapavan 公布的关于应用自身行为的规则，没有询问这些开发者。Datapavan 没有在这些应用的问题跟踪系统中查找以往关于这些默认设置的讨论。"
---
