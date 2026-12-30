---
title: "v2rayNG, NekoBox, FlClash and Clash Mi are set by default to use Alibaba's or Tencent's resolvers for some lookups"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  head: "v2rayNG, NekoBox, FlClash, Clash Mi: Alibaba in DNS defaults"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG on GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan read on 19 December the public source of four Android apps that people use with proxy servers. Each resolves some names on the phone itself, directly from the user's own network address, and its default settings name AliDNS, run by Alibaba, or DNSPod, run by Tencent, for those lookups: v2rayNG for the sites its rules send outside the tunnel; NekoBox for those and for the names of the proxy servers it connects to; FlClash whenever a profile brings no DNS settings of its own; Clash Mi in every resolver list it sets, ahead of Google's and Cloudflare's. How FlClash's and Clash Mi's core uses these lists, and which names it resolves on the phone, was not read. NekoBox's repository is archived; the other three are maintained."
  why: "Whoever runs such a resolver learns those names and the address that asked, though not the traffic itself. Each app's settings let you change its direct resolver, and the DNS lists of Clash Mi and FlClash, to one you trust."
  disputed: "The makers were not asked, as Datapavan's published rule for an app's own behaviour says. Datapavan did not search the apps' trackers for earlier discussion of these defaults."
---

## Background

Before a phone connects to a website, it looks up the site's name with a DNS resolver, which turns the name into an address. Whoever runs that resolver learns each name and the address that asked. Apps that people use with proxy servers, often to get around censorship, resolve some names themselves, on the phone, rather than through the proxy server: the names of sites they send outside the tunnel ("direct"), and some of their own lookups. Those lookups go out directly, from the user's own network address, to a resolver set in the app.

## What happened

On 19 December 2026 Datapavan read the public source of four such Android apps, at the latest commit of each main branch, through GitHub's API, and checked the latest release where it differed. Its lab had also seen one of these defaults in use. It found:

- **v2rayNG** (latest code of 18 December, the 2.4.7 pre-release): its "domestic" resolver, shown in its settings as the direct DNS, defaults to 223.5.5.5, AliDNS, run by Alibaba. It resolves the names its routing rules send direct, and those queries go outside the tunnel. With its default rule set, those names are local names, the names of public resolvers in China, and sites listed as Chinese; a user who chooses other rules, or adds direct rules for other sites, sends those names to the same resolver unless they change it.
- **NekoBox** (release 1.4.2, 9 February 2026): its direct resolver defaults to AliDNS over HTTPS, and it resolves through it the names of the proxy servers the user connects to, the name of its remote resolver and the names its rules send direct. In a lab run in November 2026, NekoBox 1.4.2's own connection was seen going to 223.5.5.5 on port 443. Its repository is archived, read-only, so no change to this default can be expected.
- **FlClash** (17 December, the same in release v0.9.6): when a profile brings no DNS settings of its own, it turns DNS on with two resolvers, DNSPod over HTTPS, run by Tencent, and AliDNS over HTTPS. If the user turns on the app's own DNS settings, the values they start from again put Chinese resolvers first.
- **Clash Mi** (18 December, the same in release v1.0.34.2003): by default it replaces a profile's DNS settings with its own, and each of its four resolver lists starts with AliDNS (223.5.5.5) and DNSPod (119.29.29.29), before Google's and Cloudflare's.

Under the project's rule for an app's own behaviour (ADR 0064, decision 1), this is published directly, and the makers were not asked first.

## Who is affected

Users of these four apps on Android. Alibaba or Tencent can learn some of the names the user's phone looks up, together with the user's own network address: in v2rayNG and NekoBox, the names of sites sent direct, and in NekoBox also the names of the proxy servers the user connects to, whatever the rules. In FlClash and Clash Mi the lists for such names are made of, or headed by, these resolvers. These are names, not the contents of the user's traffic, and the proxy server still carries the traffic the rules send through it. In v2rayNG and NekoBox, the resolvers for names sent through the proxy default to Cloudflare's and Google's.

## What a person can do

Each app has settings to change these resolvers. The project's findings page suggests setting, in each app's DNS settings, the direct (or "domestic") resolver, and in Clash Mi and FlClash each list, to a resolver you trust; in FlClash, a profile that brings its own DNS settings also replaces the default. NekoBox is no longer maintained, but its settings still let you change the direct resolver.

## What is disputed or not known

The makers were not asked, and the project did not search the four apps' issue trackers for earlier discussion of these defaults; an answer from a maker, if one comes, will be quoted on the findings page. Not checked: what each app sends to these resolvers on a phone, beyond NekoBox's connection seen in the lab; how FlClash's and Clash Mi's core chooses among the servers in a list and which other names it resolves on the phone; other versions; and forks of these apps.

## Sources

- Datapavan, [v2rayNG, NekoBox, FlClash and Clash Mi: default resolvers run by Alibaba and Tencent](https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md), 19 December 2026.
- v2rayNG on GitHub, [AppConfig.kt, line 158, at commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158).
- NekoBox on GitHub, [DataStore.kt, line 117, at commit 5768494](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/database/DataStore.kt#L117).
- FlClash on GitHub, [clash_config.dart, lines 22 to 33, at commit 75e06da](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L22-L33).
- Clash Mi on GitHub, [clash_setting_manager.dart, lines 178 to 225, at commit f97cecd](https://github.com/KaringX/clashmi/blob/f97cecd716e975245c5945cb61d29ed92b17c31d/lib/app/modules/clash_setting_manager.dart#L178-L225).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 December 2026.
