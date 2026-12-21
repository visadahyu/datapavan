---
title: "Free VPN apps on Google Play secretly turned phones into proxies"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "HUMAN's researchers listed 28 Google Play apps, 17 of them free VPNs, that turned Android devices into proxy nodes through a hidden code library, PROXYLIB, which was later also offered to app makers as a monetisation SDK by LumiApps. Google removed all 28 and said Play Protect disables them."
  why: "A free VPN can use your connection for other people's traffic, and the signs may be only slow internet or blocked sites."
  disputed: "The link to proxy seller Asocks is HUMAN's own assessment, and it is unclear how much the apps' developers knew."
---

## Background

A residential proxy network sells the use of ordinary people's internet connections, so that its customers' traffic seems to come from home addresses. HUMAN, a security company, notes that criminals use such networks to hide password spraying, ad fraud and credential stuffing, and that some of these networks are built by putting hidden code into apps that people install without knowing.

## What happened

In May 2023 researchers at a measurement company, IAS, found that a free VPN app, Oko VPN, turned the phones it ran on into proxy nodes; Google removed it from Google Play. Building on that, HUMAN's Satori team found 28 more apps on Google Play with the same hidden code library, which it named PROXYLIB, and published its findings on 26 March 2024. Malwarebytes reports that 17 of the 28 were free VPNs.

When one of these apps started, it registered the phone with a control server and opened a lasting connection through which other people's web traffic was forwarded, without the user's awareness. The code restarted when the phone did and ran as a foreground service to stay alive.

From late May 2023 HUMAN saw a later version offered as a "monetization" SDK by LumiApps, which used the same server infrastructure. App makers could build it into their apps, and anyone could upload an app's installation file to have the SDK added to it, without the source code. HUMAN found hundreds of apps containing it in third-party app repositories, mostly modified versions of known apps, and several developers who had put it into apps on Google Play. HUMAN also found evidence linking PROXYLIB to Asocks, a company that sells residential proxies: it saw requests to Asocks pass out through its own infected test phone.

After HUMAN's research, Google removed the 28 apps from Google Play. HUMAN says Google Play Protect, on by default on Android devices with Google Play services, now protects users from PROXYLIB and can warn about or block such apps even when they come from outside Google Play.

## Who is affected

Android users who installed one of the 28 apps from Google Play, most of them free VPNs, or one of the modified apps carrying the LumiApps SDK from third-party sites. HUMAN's list of package names includes apps such as com.okovpn.app, com.yellowflashvpn, com.fastflyvpn and com.turbotunnelvpn. HUMAN found that Oko VPN's iOS version was not malicious.

## What a person can do

Malwarebytes advises uninstalling any of the listed apps installed before they were removed from Google Play, not installing apps from third-party websites, and not installing free VPNs. It notes that people affected might notice slow internet, because their bandwidth is used by others, and that their IP address may at some point be blocked by websites. HUMAN points to Google Play Protect, which is on by default on devices with Google Play services.

## What is disputed or not known

The link to Asocks is HUMAN's assessment: it says it believes the operators sell access through Asocks. Asocks' website gives no information on how its residential proxies are obtained, HUMAN notes. How much each app's developer knew is not clear: the LumiApps service let anyone add the SDK to an existing app. How many phones were enrolled is not stated in HUMAN's report.

## Sources

- BleepingComputer, [report on the free VPN apps on Google Play that turned phones into proxies](https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/), March 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1 April 2024.
- HUMAN Satori Threat Intelligence, [PROXYLIB and LumiApps Transform Mobile Devices into Proxy Nodes](https://www.humansecurity.com/learn/blog/satori-threat-intelligence-alert-proxylib-and-lumiapps-transform-mobile-devices-into-proxy-nodes/), 26 March 2024.
