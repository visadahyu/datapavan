---
title: "v2rayNG, NekoBox, FlClash and Clash Mi are set by default to use Alibaba's or Tencent's resolvers for some lookups"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG on GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan read on 19 December the public source of four Android apps that people use with proxy servers. Each resolves some names on the phone itself, directly from the user's own network address, and its default settings name AliDNS, run by Alibaba, or DNSPod, run by Tencent, for those lookups: v2rayNG for the sites its rules send outside the tunnel; NekoBox for those and for the names of the proxy servers it connects to; FlClash whenever a profile brings no DNS settings of its own; Clash Mi in every resolver list it sets, ahead of Google's and Cloudflare's. How FlClash's and Clash Mi's core uses these lists, and which names it resolves on the phone, was not read. NekoBox's repository is archived; the other three are maintained."
  why: "Whoever runs such a resolver learns those names and the address that asked, though not the traffic itself. Each app's settings let you change its direct resolver, and the DNS lists of Clash Mi and FlClash, to one you trust."
  disputed: "The makers were not asked, as Datapavan's published rule for an app's own behaviour says. Datapavan did not search the apps' trackers for earlier discussion of these defaults."
---
