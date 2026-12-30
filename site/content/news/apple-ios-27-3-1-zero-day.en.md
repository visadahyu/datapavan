---
title: "iOS 27.3.1 fixes a backup flaw that may have been used in targeted attacks on iPhones"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "iOS 27.3.1 fixes an iPhone flaw that may have been exploited"
  source: "Apple"
  link: "https://support.apple.com/en-us/150281"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html"
  what: "On 21 December Apple released iOS 27.3.1 and iPadOS 27.3.1, which fix a flaw in the backup component of iPhones and iPads that, by Apple's account, may already have been used to attack specific people. A crafted database file could make the device run an attacker's code (CVE-2026-145459). The same update fixes a fault in checking certificates, which could let someone who controls the network intercept traffic (CVE-2026-114015), and a leak that could show websites a person's IP address with Private Relay on (CVE-2026-145443)."
  why: "The certificate check is how a phone makes sure it is talking to the real site or service, so the flaw could let someone in control of the network stand between the two. Apple fixed it for older devices too, in iOS and iPadOS 18.7.13, iPadOS 26.7.5 and iPadOS 17.7.12. The pages for those versions list only that fix, not the other two."
  disputed: "Apple does not say who was attacked, by whom or how often. The Hacker News infers from Citizen Lab's part in reporting the backup flaw that mercenary spyware may be involved; Apple does not say so. That the certificate flaw has been in devices since 2018 is one outside researcher's estimate. Tommy Mysk, one of the two researchers credited with the Private Relay leak, says 27.3.1 fixes it but that the phone's DNS settings can still leak."
---

## Background

A zero-day is a flaw that attackers used before a fix existed. Apple says little about such cases: as a rule it does not discuss a security issue until it has investigated and a fix is available.

TLS is the encryption that protects web and app traffic on its way. It works only if the phone checks the certificate, the proof that the other side is who it claims to be.

Private Relay is part of the paid iCloud+ subscription. It sends Safari's traffic through two relays, so that websites do not see the person's IP address.

## What happened

On 21 December 2026 Apple published three fixes in iOS 27.3.1 and iPadOS 27.3.1:

- **The backup flaw** (CVE-2026-145459), in a component called MobileBackup. Handling a crafted SQLite database, a common file format for app data, could run an attacker's code. Apple says it knows of a report that the flaw may have been used in "an extremely sophisticated attack against specific targeted individuals" on versions before iOS 27.3. It credits Maddie Stone of OpenAI and Bill Marczak of Citizen Lab.
- **The certificate flaw** (CVE-2026-114015), in the boringssl component. Apple says an attacker in a privileged network position may be able to intercept traffic. Alex Radocea, founder of Supernetworks, studied the fix: when the first certificate, the one that identifies the site, could not be read, the code went on and accepted it anyway.
- **The Private Relay leak** (CVE-2026-145443), in WebKit, the engine behind Safari. A website might learn a person's IP address with Private Relay on. The researchers Talal Haj Bakry and Tommy Mysk had reported the same leak, which Apple fixed in iOS 26.6.1; The Hacker News wrote on 15 December that it had come back with iOS 27.3.

On 22 December the US cybersecurity agency CISA added the backup flaw to its list of flaws known to be exploited. The Hacker News says US federal civilian agencies have until 25 December to install the fix.

## Who is affected

- All three fixes, in 27.3.1: iPhone 11 and later; iPad Pro 12.9-inch from the 4th generation, iPad Pro 11-inch from the 2nd, iPad Air from the 4th, iPad from the 9th and iPad mini from the 6th.
- The certificate fix only, in iOS and iPadOS 18.7.13: iPhone XS, XS Max and XR, and iPad 7th generation.
- The certificate fix only, in iPadOS 26.7.5: iPad Pro 12.9-inch 3rd generation, iPad Pro 11-inch 1st generation, iPad Air 3rd generation, iPad 8th generation and iPad mini 5th generation.
- The certificate fix only, in iPadOS 17.7.12: iPad Pro 12.9-inch 2nd generation, iPad Pro 10.5-inch and iPad 6th generation.

The Hacker News lists fixes for the certificate flaw in Apple's Mac, watch, TV and other systems as well.

## What a person can do

Install the update offered for the device: 27.3.1, or the version above that matches an older model. BleepingComputer advises doing so as soon as possible, even though the known attacks were aimed at few people. Apple's list of that day's updates has no iOS 26 version for iPhones, only one for iPads.

## What is disputed or not known

Apple gives no details of the attack or its targets. That it was mercenary spyware aimed at members of civil society is an inference by The Hacker News, not Apple's word. Apple's pages for the older versions do not say whether the backup flaw or the Private Relay leak exists there.

Radocea compares the certificate flaw to "goto fail", a serious Apple flaw of 2014, and estimates that it has been in devices since 2018. Apple gives no such date and does not say that this flaw was exploited. Mysk told The Hacker News that requests made to look up site names in advance still reveal the iPhone's DNS settings after the update.

## Sources

- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21 December 2026.
- The Hacker News, [Apple Patches iPhone Zero-Day Vulnerability Suspected of Exploitation in Targeted Attacks](https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html), 22 December 2026.
- Apple, [About the security content of iPadOS 26.7.5](https://support.apple.com/en-us/150282), 21 December 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21 December 2026.
- Apple, [About the security content of iPadOS 17.7.12](https://support.apple.com/en-us/150284), 21 December 2026.
- Apple, [Apple security releases](https://support.apple.com/en-us/100100), read on 23 December 2026.
- BleepingComputer, [Apple patches MobileBackup zero-day flaw exploited in attacks](https://www.bleepingcomputer.com/news/security/apple-patches-mobilebackup-zero-day-flaw-exploited-in-attacks/), 22 December 2026.
- Supernetworks, [Apple TLS is bugged, yet again](https://www.supernetworks.org/pages/blog/never-a-boring-ssl), by Alex Radocea, 21 December 2026.
- The Hacker News, [Apple iOS 27.3 Brings Back iCloud Private Relay Bug Exposing Real IP Addresses](https://thehackernews.com/2026/12/apple-ios-273-brings-back-icloud.html), 15 December 2026.
- CISA, [CISA Adds Two Known Exploited Vulnerabilities to Catalog](https://www.cisa.gov/news-events/alerts/2026/12/22/cisa-adds-two-known-exploited-vulnerabilities-catalog), 22 December 2026.
