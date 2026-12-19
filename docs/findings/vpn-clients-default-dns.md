# v2rayNG, NekoBox, FlClash and Clash Mi: default resolvers run by Alibaba and Tencent

- **Published:** 2026-12-19, under [ADR 0064](../decisions/0064-findings-in-other-makers-apps.md), decision 1: an
  app's own behaviour is published directly. The makers were not asked before publication.
- **Apps:** four Android clients that people use with proxy servers, often to get around censorship: v2rayNG
  (`com.v2ray.ang`), NekoBox (`moe.nb4a`), FlClash (`com.follow.clash`) and Clash Mi (`com.nebula.clashmi`).
- **Method:** reading each maker's public source on 2026-12-19, at the latest commit of its main branch, through
  GitHub's API, and checking the latest release where it differs. The project's lab also saw one of these defaults in
  use (below).
- **What a default resolver is here.** These apps resolve some names themselves, on the phone, rather than through
  the proxy server: the names of sites they send outside the tunnel ("direct"), and some of their own lookups. Those
  lookups go out directly, from the user's own network address, to a resolver set in the app. Whoever runs that
  resolver learns each name and the address that asked.

| App | Repository, commit read | Maintained? | Default for its own and direct lookups |
|---|---|---|---|
| v2rayNG | [`2dust/v2rayNG`](https://github.com/2dust/v2rayNG) at [`c149b06`](https://github.com/2dust/v2rayNG/commit/c149b06cdcc7b548e83e2146be3cf268db8442b0) (2026-12-18, pre-release 2.4.7) | Yes | `223.5.5.5`, AliDNS (Alibaba) |
| NekoBox | [`MatsuriDayo/NekoBoxForAndroid`](https://github.com/MatsuriDayo/NekoBoxForAndroid) at [`5768494`](https://github.com/MatsuriDayo/NekoBoxForAndroid/commit/5768494d8ae3c74a057bb6d46c0f8dc071b0d821) (2026-02-09, release 1.4.2) | No: the repository is archived (read-only) | `https://223.5.5.5/dns-query`, AliDNS over HTTPS |
| FlClash | [`concord-net/FlClash`](https://github.com/concord-net/FlClash) at [`75e06da`](https://github.com/concord-net/FlClash/commit/75e06dad8d33cb9967868e1c9e45e313b7fc7b99) (2026-12-17; the same in release v0.9.6) | Yes | `https://doh.pub/dns-query`, DNSPod (Tencent), and `https://dns.alidns.com/dns-query`, AliDNS |
| Clash Mi | [`KaringX/clashmi`](https://github.com/KaringX/clashmi) at [`f97cecd`](https://github.com/KaringX/clashmi/commit/f97cecd716e975245c5945cb61d29ed92b17c31d) (2026-12-18; the same in release v1.0.34.2003) | Yes | Lists that start with `223.5.5.5` (AliDNS) and `119.29.29.29` (DNSPod) |

## What each one does

### v2rayNG

- Its "domestic" resolver, shown in its settings as the direct DNS, defaults to `223.5.5.5`
  ([`AppConfig.kt`, line 158](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158);
  [`SettingsManager.kt`, lines 335 to 343 and 481](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/handler/SettingsManager.kt#L335-L343)).
- It resolves the names that its routing rules send direct, and its queries go direct, outside the tunnel
  ([`CoreConfigManager.kt`, lines 927 to 934 and 1062 to 1076](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/core/CoreConfigManager.kt#L1062-L1076)).
- With its default rule set
  ([`custom_routing_white`](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/assets/custom_routing_white)),
  those names are local names, the names of public resolvers in China and sites listed as Chinese. A user who picks
  another rule set, or adds direct rules for other sites, sends those names to the same resolver unless they change
  it.

### NekoBox

- Its direct resolver defaults to AliDNS over HTTPS, `https://223.5.5.5/dns-query`
  ([`DataStore.kt`, line 117](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/database/DataStore.kt#L117)),
  and goes direct
  ([`ConfigBuilder.kt`, lines 656 to 664](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/fmt/ConfigBuilder.kt#L656-L664)).
- It resolves the app's own lookups: the names of the proxy servers the user connects to
  ([lines 727 to 731](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/fmt/ConfigBuilder.kt#L727-L731)),
  the name of the remote resolver, which defaults to Google's
  ([lines 666 to 674](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/fmt/ConfigBuilder.kt#L666-L674)),
  and the names its rules send direct.
- The project's lab saw it: in a run of November 2026, NekoBox 1.4.2's own connection went to `223.5.5.5` on port 443
  ([docs/spikes/2026-11-real-tools.md](../spikes/2026-11-real-tools.md)).
- The repository is archived (read-only); its last commit is that of release 1.4.2, of 2026-02-09. No change to this
  default can be expected from it.

### FlClash

- When a profile brings no DNS settings of its own, FlClash turns DNS on, in its fake-address mode, with two resolvers:
  DNSPod over HTTPS (`https://doh.pub/dns-query`, run by Tencent) and AliDNS over HTTPS
  ([`clash_config.dart`, lines 22 to 33](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L22-L33);
  applied in [`task.dart`, lines 428 to 447](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/common/task.dart#L428-L447)).
  These become the core's resolvers for the names it resolves on the phone; which names those are, direct
  connections among them, follows from the core's own rules, which were not read.
- A user's own DNS settings in the app override nothing until the user turns a setting on; the values they then start
  from again put Chinese resolvers first: `114.114.114.114` (114DNS) and `223.5.5.5` (AliDNS), then Google's
  `8.8.8.8` and Cloudflare's `1.0.0.1`, for resolving the resolvers' own names, and DNSPod and AliDNS for the rest
  ([lines 1595 and 1619](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L1595-L1619);
  these defaults are the user's starting set at
  [line 1996](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L1996)).
- In November 2026 the project read a different default at an earlier commit: a fallback resolver, `223.5.5.5`. The
  code has changed since; the operators have not.

### Clash Mi

- By default, Clash Mi replaces a profile's DNS settings with its own, in its fake-address mode
  ([`clash_setting_manager.dart`, lines 282 to 304](https://github.com/KaringX/clashmi/blob/f97cecd716e975245c5945cb61d29ed92b17c31d/lib/app/modules/clash_setting_manager.dart#L282-L304)).
- Each of its four lists, for general lookups, for the resolvers' own names, for the proxy servers' names and for
  direct connections, starts with `223.5.5.5` (AliDNS) and `119.29.29.29` (DNSPod), before Google's and Cloudflare's;
  the general list adds AliDNS over TLS and over HTTPS
  ([lines 178 to 225](https://github.com/KaringX/clashmi/blob/f97cecd716e975245c5945cb61d29ed92b17c31d/lib/app/modules/clash_setting_manager.dart#L178-L225)).
  How its core picks among the servers of a list was not read.

## What it means for their users

- Alibaba or Tencent can learn some of the names the user's phone looks up, from the user's own network address: in
  v2rayNG and NekoBox, the names of sites sent direct, and in NekoBox the names of the proxy servers the user connects
  to. In FlClash and Clash Mi, the lists for those names are made of (FlClash) or headed by (Clash Mi) these
  resolvers, but how their core uses the lists was not read.
- Which names are sent direct depends on the rules. With v2rayNG's default rule set they are local names and sites
  listed as Chinese, so a user who seldom visits such sites sends few names there; NekoBox's proxy server names go
  there whatever the rules. The resolvers for names sent through the proxy default to Cloudflare's in v2rayNG and
  Google's in NekoBox.
- These are names, not the contents of the user's traffic, and the proxy server still carries the traffic that the
  rules send through it.
- Each app has settings in which the user can change these resolvers.

## What users can do

- In each app's DNS settings, set the direct (or "domestic") resolver, and in Clash Mi and FlClash each list, to a
  resolver you trust. In FlClash, a profile that brings its own DNS settings also replaces the default.
- NekoBox is no longer maintained: its settings still let you change the direct resolver.

## The makers' answers

Not asked, as ADR 0064, decision 1 says. The project did not search the four trackers for earlier discussion of these
defaults. An answer from a maker, if one comes, will be quoted here.

## What was not checked

- What each app sends to these resolvers on a phone, beyond NekoBox's connection seen in the lab.
- How each app's core chooses among several resolvers in one list; and, in FlClash and Clash Mi, which other names
  their core resolves on the phone (for rules that need an address, for example), and whether other settings change
  which lookups go direct.
- Versions other than those named above, and forks of these apps.
