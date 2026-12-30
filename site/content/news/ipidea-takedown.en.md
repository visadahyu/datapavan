---
title: "Google disrupts IPIDEA, a proxy network built on ordinary apps"
date: 2026-01-29
categories: ["malware", "data"]
params:
  head: "IPIDEA: Google disrupts a proxy network in ordinary apps"
  source: "Google Threat Intelligence Group"
  link: "https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network"
  source2: "iTnews"
  link2: "https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262"
  what: "Google took legal action against IPIDEA and identified over 600 Android apps whose code connected to it, often through SDKs that paid developers per download. Their users' phones could carry strangers' traffic. Google says Play Protect on certified devices now warns about and removes apps known to use them."
  why: "An app you chose for something else can lend your connection to others, and that traffic is tied to your address."
  disputed: "IPIDEA denies ever running or controlling a botnet and says Google did not contact it first. It accepts that open networks can be abused and that some resellers do not fully apply its customer checks."
---

## Background

A residential proxy network sells the use of ordinary home internet connections: a customer's traffic goes out through someone's phone, computer or TV box and appears to come from that household's address. Google's Threat Intelligence Group (GTIG) explains that such networks need code running on millions of consumer devices. It gets there preloaded on devices, through apps that carry hidden proxy code, or through apps that pay people for their "spare bandwidth".

## What happened

On 29 January 2026 GTIG said that Google and partners had acted that week against IPIDEA, which it believes is one of the largest residential proxy networks in the world. Google took legal action to take down domains used to control devices and route traffic through them, and domains used to market IPIDEA's products; shared technical details of IPIDEA's software kits with platforms, law enforcement and researchers; and made Google Play Protect warn users about and remove apps known to contain these kits, and block new installs. GTIG believes this reduced the pool of devices available to the operators by millions.

GTIG says the same people control a range of proxy and VPN brands that look independent, and several software development kits (SDKs) that developers can build into their apps for money, usually paid per download: Castar SDK, Earn SDK, Hex SDK and Packet SDK. Once an app contains such a kit, the device becomes an exit node of the network, while the app goes on doing its normal job. GTIG found over 600 Android apps, from several download sources, with code that connects to the network's control servers; most were ordinary utilities, games and content apps. Some free VPN apps of the same operators, such as Galleon VPN and Radish VPN, also joined devices to the network without clear disclosure. GTIG also found 3,075 Windows files that contacted the network.

GTIG says IPIDEA's kits helped add devices to botnets such as BadBox 2.0, Aisuru and Kimwolf, and that in one week in January 2026 it saw over 550 threat groups use IPIDEA exit nodes to hide their activity.

## Who is affected

People with apps carrying these kits, on Android and other systems, and owners of uncertified devices such as TV boxes with hidden proxy software. GTIG says such users lend their address to others' activities, which can get them flagged or blocked, and that traffic they do not control passes through their device; its analysis found that IPIDEA's proxy also sent traffic to the devices themselves, which can expose other devices on the same home network.

## What a person can do

GTIG advises being extremely wary of apps that pay for "unused bandwidth" or "sharing your internet"; using official app stores; reviewing the permissions of third-party VPN and proxy apps; keeping Google Play Protect switched on; and buying connected devices such as TV boxes from reputable makers, checking whether a device is Play Protect certified.

## What is disputed or not known

IPIDEA, which iTnews says is part of Jiangsu Aidi Information Technology, answered in a statement on its website. It said it has never operated or controlled a botnet and will not, denied being the operator or technology provider of BadBox 2.0, and said GTIG did not contact it before publishing. It said apps using its SDK must tell users at first start that their device may act as an exit node, and that it checks customers' identities, though it admitted that some resellers do not strictly apply those checks. It acknowledged that any open network can be abused. GTIG notes that overlaps between proxy networks make exact counting and attribution difficult. iTnews reported on 4 February 2026 that IPIDEA's corporate website had become unreachable.

## Sources

- Google Threat Intelligence Group, [No Place Like Home Network: Disrupting the World's Largest Residential Proxy Network](https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network), 29 January 2026.
- iTnews, [Global proxy operator IPIDEA denies Google's malicious intent allegations](https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262), 30 January 2026, updated 4 February 2026.
