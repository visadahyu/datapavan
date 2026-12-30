---
title: "Study links VPN apps with over 700 million downloads into three families"
date: 2025-08-14
categories: ["vpns", "flaws"]
params:
  head: "Study links VPN apps with 700M+ downloads into 3 families"
  source: "Mixon-Baca, Knockel and Crandall (FOCI 2025)"
  link: "https://petsymposium.org/foci/2025/foci-2025-0008.php"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/"
  what: "Researchers tied Android VPN apps with over 700 million combined Google Play downloads into three families that look like separate companies. Some share hard-coded passwords that the paper says could let an attacker decrypt traffic."
  why: "A VPN app sees all your traffic, and a store listing may not show who runs it or how well it protects you."
  disputed: "Help Net Security later clarified that not all studied providers deliberately hide ownership. Separately, the developer of Snap VPN told the Tech Transparency Project in 2025 that it operates independently and has no affiliation with Qihoo 360."
---

## Background

A VPN app carries all of a phone's internet traffic, so its users have to trust whoever runs it. Earlier reports, by VPN Pro and then by the Tech Transparency Project (TTP), had linked several VPN providers that appear separate, among them Innovative Connecting, Autumn Breeze and Lemon Clove, to a single owner and to Qihoo 360, a Chinese security company that the United States sanctioned in June 2020. Shadowsocks, a protocol many of these apps use, was designed to get around censorship, not to keep traffic private, as the researchers point out.

## What happened

In a paper at the FOCI 2025 workshop, Benjamin Mixon-Baca of Arizona State University, Jeffrey Knockel of Citizen Lab and Bowdoin College, and Jedidiah Crandall of Arizona State University studied popular Android VPN apps. Using business filings, the apps' code, and their network traffic, they grouped seemingly distinct providers into three families, whose apps together have more than 700 million downloads on Google Play.

- **Family A:** Innovative Connecting, Autumn Breeze and Lemon Clove, with eight apps including Turbo VPN, VPN Proxy Master, Snap VPN and VPN Monster. The apps had nearly identical code and shared servers. They carried a hard-coded Shadowsocks password, encrypted with weak, outdated settings. The researchers showed that someone who knows such a password and can watch the traffic between the app and its server can decrypt it. Even without the location permission, the apps looked up the postcode of the user's public IP address and sent it to a Firebase server, although their privacy policies said they collect no addresses.
- **Family B:** five providers with eight apps, among them Global VPN, XY VPN and Super Z VPN. They support only Shadowsocks, pick one of 14 hard-coded passwords, and all their servers are with one hosting company. Two of these apps' privacy policies explicitly mention Innovative Connecting.
- **Family C:** two providers, behind X-VPN and Fast Potato VPN, which share a custom tunnelling protocol, the same pre-shared key and the same code protections.

The apps of all three families were also open to an attack in which someone on the network can infer whom the phone is talking to. Help Net Security reported the paper on 19 August 2025.

## Who is affected

Users of the named Android apps from Google Play, in any country. The researchers note that, with a hard-coded password, users' communications can be more exposed to eavesdroppers than with no VPN at all. They also found three of the apps they analysed with no apparent links to other VPNs.

## What a person can do

The researchers advise that, for now, users avoid Shadowsocks from these providers until they fix the problems, and that users who value privacy avoid Shadowsocks more generally, including in these apps, since it was not designed for privacy. They add that VPN providers using Shadowsocks should be open with users about its risks.

## What is disputed or not known

On 29 August 2025 Help Net Security amended its article to make clear that not all the providers it covered deliberately hide their ownership, and that the researchers did not find hidden ties between all the apps studied. In June 2025, Autumn Breeze, listed as Snap VPN's developer on Google Play, told TTP that it is incorporated in Singapore, "operates independently" and "has no affiliation with Qihoo 360". TTP writes that Qihoo 360 at one point acquired Autumn Breeze and appeared to sell it in 2020, shortly after the sanctions, but that Autumn Breeze's records kept listing a director whose name matches that of a person who ran Qihoo 360's mobile security unit. The paper does not say whether the providers fixed the problems after publication.

## Sources

- Benjamin Mixon-Baca, Jeffrey Knockel and Jedidiah R. Crandall, [Hidden Links: Analyzing Secret Families of VPN Apps](https://petsymposium.org/foci/2025/foci-2025-0008.php), Free and Open Communications on the Internet (FOCI) 2025, issue 2, pages 18–27.
- Help Net Security, [Android VPN apps used by millions are covertly connected AND insecure](https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/), 19 August 2025, updated 29 August 2025.
- Tech Transparency Project, [Spot Check: Apple and Google Still Have a Chinese VPN Problem](https://www.techtransparencyproject.org/articles/spot-check-apple-and-google-still-have-a-chinese-vpn-problem), 12 June 2025.
