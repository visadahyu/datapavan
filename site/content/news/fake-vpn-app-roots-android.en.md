---
title: "Fake VPN app for Android can take full control of phones without November's fix, Kaspersky says"
date: 2026-12-30
categories: ["malware", "vpns", "flaws"]
params:
  head: "Fake VPN app can take over Android phones, Kaspersky says"
  source: "Kaspersky"
  link: "https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android"
  source2: "Android Security Bulletin"
  link2: "https://source.android.com/docs/security/bulletin/2026/2026-11-01"
  what: "Kaspersky reported on 30 December that people who searched for a VPN app downloaded a fake one from phishing pages, as an APK file. By its account the app lets attackers take the private keys of crypto wallets, see the screen, use the camera and microphone, read text messages and list the installed apps. On devices where a flaw that Google fixed in November is still open, attackers could gain root access, the highest level of control. Kaspersky does not name the app or say how many devices were hit."
  why: "With root access the attackers can give the device commands without the owner tapping or approving anything. The flaw, CVE-2026-43284, is fixed on Android devices with the security patch level of 5 November 2026 or later. That does not make the app harmless on an updated phone: Kaspersky says that the attackers can also lay a false sign-in page over any app the owner opens, to get a password."
  disputed: "The report comes from Kaspersky alone, which sells protection against such apps. It does not say in which countries the app was found, whether money was stolen or who is behind it. ESET described another Android app that uses the same flaw, GhostBroker, on 17 December; neither firm links the two."
---

## Background

An APK is the file from which Android installs an app. Someone who downloads one from a website does without the checks of an app store.

Rooting a phone means gaining control over the whole system, past the barriers that keep one app away from the data of others. Google lists the flaw used here as high severity, in the part of Android's core that handles networking.

## What happened

On 30 December 2026 Kaspersky published a short warning with pictures of some of the phishing pages, in English and Spanish. People reached them while searching for a VPN app.

On a device without the fix, Kaspersky says, the attackers could use the flaw to get root access and then Android's command line, a tool that takes written commands. With the private keys of a crypto wallet they could transfer the money out of it.

**The same flaw in another app.** GhostBroker, which ESET described on 17 December, came from a fake investment site and used this flaw together with a second one. The app that Kaspersky describes poses as a VPN, and Kaspersky names only the one flaw. Neither firm says that the two belong together.

## Who is affected

People who installed a VPN app from one of these pages, on any kind of Android device. Root access is possible where the flaw is still open. Security updates reach phones at different times, and older models may not get them at all, VPNCompare notes.

## What a person can do

- Check the security patch level. On many phones it is under Settings, About phone, Android version, in the line "Android security update"; the names vary between makers. 5 November 2026 or later includes the fix. The level of 1 November alone does not promise it.
- Install apps only from trusted sources and do not tap links you are not sure of, Kaspersky advises. VPNCompare puts it this way for VPNs: from Google Play, or from a link on the provider's own website with its address checked carefully, rather than from the first download button in the search results.
- Where Google Play is blocked, that leaves the provider's own website. Neither source says what to do where that is blocked too. A download page found through a search is no substitute: this is how the fake app reached people.
- Anyone who recently installed a VPN from an unfamiliar website should remove it and run a security scan, VPNCompare advises. If there are signs that the phone was taken over, it calls a factory reset the safer option.
- It also advises moving a crypto wallet's money to a new wallet made on a different device, and changing important passwords from another device too.

## What is disputed or not known

Kaspersky's text does not give the name under which the app appeared, so a reader cannot check a phone for it by name. It does not say whether the app was ever in a store, whether it works as a VPN, or whether removing it is enough to end an attack.

The flaw itself is not in doubt: it is in Google's bulletin, and ESET found it used in GhostBroker. VPNCompare, whose advice is given above, says that it may earn commission from the links on its site, which recommends VPNs.

## Sources

- Kaspersky, [Kaspersky finds a backdoor in a fake VPN app for Android](https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android), 30 December 2026.
- Android Open Source Project, [Android Security Bulletin, November 2026](https://source.android.com/docs/security/bulletin/2026/2026-11-01), 2 November 2026, updated on 22 December 2026.
- VPNCompare, [Fake Android VPN App Can Take Over Phones and Steal Crypto Keys, Kaspersky Warns](https://www.vpncompare.co.uk/fake-android-vpn-app-kaspersky-warning/), 31 December 2026.
- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17 December 2026.
- Google, [Check & update your Android version](https://support.google.com/android/answer/7680439), read on 1 January 2027.
