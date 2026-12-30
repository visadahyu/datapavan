---
title: "GreedyRat turns cheap Android TV boxes into proxies and rented virtual phones"
date: 2026-11-30
categories: ["malware"]
params:
  head: "GreedyRat: cheap Android TV boxes turned into proxies"
  source: "XLab, Qianxin"
  link: "https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/"
  source2: "Security Affairs"
  link2: "https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html"
  what: "Qianxin's XLab reported a botnet that sells the bandwidth of infected Android TV boxes through an average of 6 to 8 bandwidth-sharing services on each box, and runs virtual phones on them for rent. One operator account showed more than 450,000 active devices on 28 September, nearly all on home connections; Brazil had the largest share of its DNS requests. Models seen infected include T95MAX, T95N, MXQ PRO, A95X F3 and HK1 RBOX boxes and the hy320 projector."
  why: "Infection can come with the device: one box model downloaded the malware in a firmware update, and the group also sells boxes of its own."
  disputed: "XLab has not reproduced the infection through the firmware update and cannot say whether a maker's server was compromised or a maker took part; it says the MAC address prefixes it lists do not show that their owners are involved. The device counts are its estimates. Partner agencies took over a core domain on 9 November, but XLab warns that the operators can regain control through update channels."
---

## Background

Some services pay people a small "passive income" for sharing their internet connection; XLab, the threat research lab of the Chinese security company Qianxin, notes that their business is in effect a residential proxy network, which sells access through ordinary home connections. Proxyjacking is the use of such services on a device without its owner's permission. Low-priced Android TV boxes, which plug into a television, are a frequent target of botnets.

## What happened

On 14 July 2026 XLab captured a suspicious program named "daemon12138". It turned out to be a new kind of botnet for Android TV boxes, which XLab named GreedyRat because it packs six to eight bandwidth-sharing kits into each infected device, out of 15 different kits it found, including Pawns and Repocket. XLab published its report on 30 November 2026.

GreedyRat makes money in several ways: it sells the boxes' bandwidth through those services, without the owners' knowledge; it sells residential proxies and "cloud phones" to customers directly; and it clicks on ads. The cloud phones are virtual Android phones that it runs inside infected boxes, using QEMU or Docker, for activities such as fake engagement, account farming and financial fraud. XLab says this is the first time a cloud phone farm has been seen built on large numbers of real, compromised devices. Its samples also support DDoS attacks. The group runs its own sales platform for Android boxes, advertised with the line "our boxes make you money", which lets it preinstall the malware.

XLab found the earliest samples from August 2023; one command domain has resolved since November 2022. Through the statistics of the services' accounts, it counted more than 450,000 active infected devices on 28 September 2026 from a single account, 97.9% of them on residential connections, and collected more than 660,000 device network (MAC) addresses. On 9 November 2026, XLab says, partner agencies took over the core domain aibigdatausa, and the operators temporarily lost control.

## Who is affected

Owners of Android TV boxes. XLab confirmed infections on the T95MAX, T95N, MXQ PRO, A95X F3 and HK1 RBOX boxes and the hy320 projector with TXCZ firmware. In 2025 a user on the XDA forums found that an A95X F3 Air box automatically downloaded a firmware update, A95X_F3_AIR_M-9.0.0-202502281521, that contained the malware. By DNS requests, the countries with the most infections were Brazil (19.4%), South Africa, Colombia, Venezuela, Argentina, Spain, the United States, Ecuador, Uzbekistan and Chile; the United States ranked first in bandwidth used.

## What a person can do

XLab suggests that Android box owners check whether their device's MAC address starts with one of four prefixes it found in 83.4% of the infected devices: c4:2a:fe, cc:f3:05, 00:1a:79 or 68:1d:ef. If it does, and the box often lags for no clear reason, it advises being alert and using the technical details in its report to check further. Security Affairs notes that infection can happen before a device is bought.

## What is disputed or not known

XLab has not reproduced the infection through the firmware update, so it cannot say whether the maker's update server was compromised or the maker itself runs GreedyRat. It stresses that the MAC address prefixes do not mean the companies that registered them are involved, since contract manufacturing and white-label sales are common in the box industry. The 450,000 figure comes from one account only; XLab conservatively describes the botnet as having more than 100,000 devices active each day. It warns that, although the core domain was taken over, the operators can push new samples through the boxes' update channel and regain control, and that mainstream security products detect GreedyRat's samples poorly.

## Sources

- XLab, Qianxin, [Greedyrat Turns Android TV Boxes Into a Money-Printing Cloud Phone Farm & Proxyjacking Empire](https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/), 30 November 2026.
- Security Affairs, [GreedyRat Malware Uses Android TV Boxes for Proxy Fraud and Cloud Phone Farms](https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html), 2 December 2026.
