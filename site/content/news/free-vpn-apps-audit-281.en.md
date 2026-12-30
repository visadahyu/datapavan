---
title: "Free Android VPN apps: 29 of 281 leaked users' traffic"
date: 2026-12-28
categories: ["vpns", "data"]
params:
  source: "40C3 talk (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps"
  source2: "Wang et al. (NDSS 2026)"
  link2: "https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf"
  what: "Of 281 popular free VPN apps from Google Play, 29 leaked traffic that they should have protected, researchers from three universities found. Four of these used a tunnel with no encryption at all. Five apps fetched their VPN settings unencrypted, which lets someone on the same network send the connection to a server of their own. The study was published in February 2026 and presented again at the 40C3 congress on 28 December. The apps were picked from Google Play's search results of November 2024 and tested before the paper came out, so they may have changed since."
  why: "A VPN app handles all of a phone's internet traffic. Whoever uses one moves their trust from the internet provider to the maker of the app. The most serious of these faults cannot be seen in the app, The Hacker News notes. A badge does not settle the matter either: eleven of the apps studied had received Google Play's badge for an independent security review, the description of the talk says."
  disputed: "Google told The Hacker News in July that it acts when it finds that an app has broken its rules. It did not say whether it would review the apps named in that report. By then two of the five apps with unencrypted settings no longer sent them that way, a new test by the researchers showed. How the apps behave today is not known."
---

## Background

A VPN sends a phone's traffic through an encrypted tunnel to the provider's server, so that the internet provider or the owner of a Wi-Fi network cannot read it. The VPN provider then stands in their place.

Researchers at the University of Michigan, the University of New Mexico and IIT Delhi built a system, MVPNalyzer, to check how well Android VPN apps do this. They tested apps that work without an account or a payment, on phones with Android 14.

## What happened

**Leaks.** 24 apps let DNS queries out of the tunnel. These show which websites someone visits. Six let traffic from the browser out, and four had tunnels without encryption. Some apps are in more than one of these groups; together they are 29.

**Unencrypted data.** 61 apps sent some data unencrypted outside the tunnel. For five of them this included the file with the VPN settings. Someone on the same network could replace it and lead the phone to a server of their own. The researchers confirmed on their own phones that this works.

**Easy to recognise.** 143 apps could be recognised as VPNs by simple means, such as the ports they use. About two thirds of these claim, openly or by implication, to get around blocking.

**Tracking.** 76 apps sent the phone's advertising ID. 246 apps, more than 80 percent, contacted addresses that are on lists of advertising and tracking services.

**The five apps.** The Hacker News named them in July, with their package names, since several share their name with other apps. In the researchers' new test at that time:

- VPN Pro (com.nebulatech.voocvpnpro) and Hexa VPN (com.secure.vpn.proxy) no longer sent the file unencrypted.
- BambooVPN: Turbo Fast VPN (free.vpn.unblock.proxy.bamboovpn), Free VPN (com.appoxide.freevpn) and 101 VPN (com.shwe.vpn101) still did.

BambooVPN and VPN Pro had answered the researchers and promised to switch to HTTPS. The other three had not answered. This is how things stood in July 2026, not today.

## Who is affected

People who use one of the apps in which the study found a problem. By the paper's count these apps have been installed more than 2.2 billion times; the 24 with DNS leaks account for 360 million. The study covers free Android apps only and says nothing about iPhone apps.

## What a person can do

- Look the app up in the table on the last page of the [paper](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf). It names the apps by kind of problem and adds the package name where several share a name. It shows what was found then, not how an app is today. Four of the five apps above are not there under the names that The Hacker News gives, so a missing name does not clear an app.
- Prefer a provider that has published a recent independent security audit, The Hacker News advises, and be wary of free apps full of ads.
- Take a "verified" badge or a promise to keep no logs as a starting point, not as proof.

## What is disputed or not known

The figures differ in places. The Hacker News writes of 169 apps that are easy to recognise and of 2.4 billion installs; the paper has 143 and 2.2 billion, and this item follows the paper.

Google told The Hacker News that the badge means that an app has passed a security assessment by a lab of the App Defense Alliance. The description of the talk does not say which eleven apps had the badge, nor which problems were found in them.

The paper says that the researchers told the providers about the faults that can be exploited, but not about tracking or how easily an app is recognised. What has changed since the new test in July is not known.

## Sources

- Aaron Ortwein, [Can You Trust Your VPN? An Audit of 281 Android VPN Apps](https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps), talk at 40C3, 28 December 2026.
- Wayne Wang, Aaron Ortwein, Enrique Sobrados and others, [MVPNalyzer: An Investigative Framework for Auditing the Security & Privacy of Mobile VPNs](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf), NDSS Symposium, February 2026.
- The Hacker News, [Study of 281 Free Android VPN Apps Finds Traffic Leaks, Unencrypted Data, and Tracking](https://thehackernews.com/2026/07/study-of-281-free-android-vpn-apps.html), 10 July 2026, updated on 12 July 2026.
