---
title: "GhostBroker, Android malware from a fake investment site, can root the phone without asking"
date: 2026-12-17
categories: ["malware", "flaws"]
params:
  head: "GhostBroker: Android malware that can root the phone"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html"
  what: "ESET reported on 17 December that AuroraEx, an online investment platform it calls fraudulent, gives out an Android app, GhostBroker, that tries to take full control of the phone as soon as it is opened. The app carries 133 attack profiles for different phones and system versions and uses two known flaws in Android's core, the Linux kernel. Where an attack works, it turns on the access it needs without asking, streams the screen to its operators and lets them tap and type. The same site offers iPhone malware, DarkSwordBroker, dressed up as a free VPN called AuraTunnel, which goes after crypto wallet data and the iPhone's store of passwords."
  why: "On a phone the attack works on, Android's usual consent prompts do not appear: once the app is open, the person sees only an investment site. Both flaws are fixed on Android phones with the security patch level of 5 November 2026 or later. ESET says GhostBroker was never on Google Play, and that Play Protect, which is on by default on phones with Google Play services, stops the versions it knows."
  disputed: "ESET could not establish how many people were hit or where; from its few detections and the invitation-only sign-up it believes that the campaign may be fairly targeted. The Hacker News says it is unclear whether any phone was successfully taken over. ESET did not test the iPhone attack on patched and unpatched versions of iOS. Neither source carries an answer from AuroraEx."
---

## Background

Android keeps each app in its own closed space, away from other apps' data. Rooting a phone means gaining administrator rights over the whole system, which removes that barrier.

In the fraud known as pig butchering, people are talked into putting money into a fake investment platform, are shown invented profits, and then find that they cannot withdraw. ESET believes that AuroraEx is such a scheme. The platform has run since at least May 2025, and in October 2025 the broker review site BrokersView concluded that it appeared to be a scam.

## What happened

In October 2026, by ESET's account, the platform's operators told users that hackers had attacked it, suspended withdrawals and announced a mobile app as the remedy. On 29 October they offered the app on their own website, and the next day they said the web version would close. ESET believes that these stories were most likely pretexts to get people to install the malware. It found the Android app on 2 November and published its analysis on 17 December 2026.

GhostBroker shows the investment site while it attacks the phone in the background. It uses two flaws, known as GhostLock (CVE-2026-43499) and Dirty Frag (CVE-2026-43284). If it gains root, it:

- turns on its own accessibility service, which can read the screen and enter text;
- makes itself a device administrator, which makes it harder to uninstall;
- allows itself to capture the screen, and streams it with scrcpy, a legitimate screen-mirroring tool, without the usual consent prompt or indicator;
- takes taps, swipes and text from its operators, through a modified copy of the open-source project vitRemote.

ESET warns that the operators could in this way obtain passwords, PINs and one-time codes, and move money from banking and wallet apps. Root access is lost when the phone restarts, but while the app stays installed it can attack again. Force-stopping the app does not necessarily end the streaming.

The iPhone app works as a VPN, but it also tries to collect the keychain, where iOS keeps saved passwords, along with Apple Notes and the data of more than 150 crypto wallet apps.

## Who is affected

GhostBroker's profiles cover models from Samsung, Google, vivo and iQOO, OPPO, Xiaomi, Redmi and OnePlus, some of them recent flagships. Success depends on the model, the firmware, the kernel version and whether the flaws are patched. The iPhone malware is written to skip its main data collection on iOS 17.8 or later within version 17, 18.7.2 or later within version 18, and 26.6.2 or later within version 26. Chinese-language elements suggest to ESET that Chinese speakers may be among the main targets.

## What a person can do

ESET advises caution with investment offers, not installing apps from untrusted sources, and installing the latest security updates. On Android, check whether the patch level of 5 November 2026 or later is available for the phone.

To remove GhostBroker, ESET gives this order:

1. In the phone's security settings, find the list of device administrator apps and deactivate AURORAEX.
2. In the accessibility settings, turn off the service named vitRemote remote control.
3. Uninstall the app and restart the phone.

On an iPhone, delete the AuraTunnel app, remove any developer profile that was installed with it, and update iOS.

Removal does not undo a theft. ESET recommends changing passwords from a device that can be trusted, using two-step sign-in, checking accounts for transactions, and moving crypto to a newly created wallet.

## What is disputed or not known

The number of victims and their countries are not known. ESET dates the start of GhostBroker's distribution to the end of October 2026 with medium confidence. It thinks iPhone users may have been guided through installation by the platform's customer support, since the site gives no instructions. The attack code appears to come from public projects; ESET has no evidence that their developers are involved.

## Sources

- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17 December 2026.
- The Hacker News, [Investment Scam Spreads Android Rooting and iOS Malware Targeting 150+ Crypto Wallet Apps](https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html), 21 December 2026.
