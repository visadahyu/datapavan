---
title: "Free VPN apps on Google Play secretly turned phones into proxies"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  head: "Free VPN apps secretly turned phones into proxies"
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "HUMAN's researchers listed 28 Google Play apps, 17 of them free VPNs, that turned Android devices into proxy nodes through a hidden code library, PROXYLIB, which an SDK called LumiApps can also load. The apps were removed from Google Play, and Malwarebytes says Play Protect now protects users from PROXYLIB."
  why: "A free VPN can use your connection for other people's traffic, and the signs may be only slow internet or blocked sites."
  disputed: "The link to proxy seller Asocks is HUMAN's own assessment, and it is unclear how much the apps' developers knew."
---

## Background

A residential proxy network sells the use of ordinary people's internet connections, so that its customers' traffic seems to come from home addresses. Malwarebytes notes that criminals use such networks for advertising fraud, password spraying and credential stuffing. The Hacker News adds that some of these networks are built by tricking people into installing apps that make their devices part of the network.

## What happened

The Satori team of HUMAN, a security company, found 28 apps on Google Play carrying a hidden code library, which it named PROXYLIB, that turned the phones they ran on into proxy nodes. Malwarebytes reports that 17 of the 28 were free VPNs.

The apps contacted a remote server, enrolled the phone in the proxy network and handled requests that came from it, without the user's knowledge, The Hacker News reports.

HUMAN also found an SDK, LumiApps, that can be used to load PROXYLIB. App makers could build it into their apps, and The Hacker News reports that LumiApps also let anyone upload an app's installation file, even of a legitimate app, to have the SDK added to it. HUMAN found hundreds of apps in third-party app repositories that appeared to use LumiApps, Malwarebytes reports. HUMAN also linked PROXYLIB to Asocks, a company that sells access to proxy nodes, Malwarebytes reports.

After HUMAN's research, the 28 apps were removed from Google Play. Malwarebytes says that Google Play Protect, on by default on Android devices with Google Play services, now protects users from PROXYLIB automatically.

## Who is affected

Android users who installed one of the 28 apps from Google Play, most of them free VPNs, or one of the modified apps carrying the LumiApps SDK from third-party sites.

## What a person can do

Malwarebytes advises uninstalling any of the listed apps installed before they were removed from Google Play, not installing apps from third-party websites, and not installing free VPNs. It notes that people affected might notice slow internet, because their bandwidth is used by others, and that their IP address may at some point be blocked by websites.

## What is disputed or not known

The link to Asocks is HUMAN's assessment, which it told Help Net Security it holds with high confidence. It also noted that Asocks' website gives no information on how its residential proxies are obtained. How much each app's developer knew is not clear: HUMAN says a developer could use LumiApps without knowing what it did in the background. The sources do not say how many phones were enrolled, and The Hacker News counts 29 apps, not 28.

## Sources

- Help Net Security, [Apps secretly turning devices into proxy network nodes removed from Google Play](https://www.helpnetsecurity.com/2024/03/26/smartphone-apps-proxy-network/), 26 March 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1 April 2024.
- The Hacker News, [Malicious Apps Caught Secretly Turning Android Phones into Proxies for Cybercriminals](https://thehackernews.com/2024/04/malicious-apps-caught-secretly-turning.html), 1 April 2024.
