---
title: "iPhone AirDrop flaw could open files without a tap"
date: 2026-12-24
categories: ["flaws"]
params:
  source: "Calif"
  link: "https://calif.io/research/airdrop"
  source2: "Apple"
  link2: "https://support.apple.com/en-us/150281"
  what: "A flaw that Apple fixed on 21 December could let someone nearby pose as an iPhone's owner over AirDrop, so that the phone accepted a file and opened it without a tap, the security firm Calif reported on 24 December. In its test this worked even with AirDrop set to receive from contacts only. Calif says that it then took over the test phone with three more exploits of its own, which it has not published. The fix is in iOS 27.3.1, and in iOS 18.7.13 for the iPhone XS, XS Max and XR. Apple's own notice describes the flaw (CVE-2026-114015) only as a risk that network traffic is intercepted."
  why: "A harmful file usually needs a person to open it. Here, Calif says, the phone did that by itself, and the setting Contacts Only did not stop it. Updating closes this flaw, but not everything Calif describes: someone who has already broken into one device of an Apple Account can copy its AirDrop key and send files to the account's other devices, even when they are up to date."
  disputed: "That the flaw reaches AirDrop is Calif's finding, shown on its own phones. The Hacker News found no independent reproduction, no public answer from Apple to the AirDrop findings and no report of attacks that use this method. The takeover of the whole phone rests on Calif's account and video: the logs it published stop where the file opens."
---

## Background

AirDrop sends files between Apple devices that are near each other. A file from another person waits until the receiver taps Accept. Files between devices signed in to the same Apple Account are accepted automatically, says Apple's guide. Calif adds that such a file is also opened, in the app that handles its type.

To tell who is sending, the two devices show each other certificates, a kind of digital identity card. The flaw was in how Apple's software checked them.

## What happened

**The certificate flaw.** On 21 December Apple released iOS 27.3.1 and wrote that an attacker in a privileged network position may be able to intercept traffic. Calif studied the fix and found that the same fault affected AirDrop: a laptop could pass as the owner of the phone without having any of the owner's keys. In its video, an iPhone 18 Pro on iOS 27.3 accepts and opens a PDF that nobody touched. An iPhone 15 Pro on iOS 27.2.1 did the same. A phone on 27.3.1 refused the forged identity.

**A stolen key.** The second way does not need the flaw, and the update does not close it. Someone who already controls one device can copy the key that it uses for AirDrop and then appear as a real device of the same account. In Calif's test, a phone on iOS 27.3.1 accepted and opened a PDF sent this way.

**A separate bug.** Calif also mentions another bug, unrelated to the certificate check, which a stranger passing by could use and which still works on iOS 27.3.1. It says that it is reporting this one to Apple and gives no details until it is fixed.

## Who is affected

By Calif's account, iPhones on iOS 27.3 and earlier that have AirDrop on. It showed the flaw on two iPhones, on 27.3 and 27.2.1. The attacker has to be nearby and needs two records from the owner's Apple Account. Calif says that these are not secret: an iPhone shows them to people saved in its contacts.

Apple offers iOS 27.3.1 for the iPhone 11 and later, and iOS 18.7.13 for the iPhone XS, XS Max and XR. The Hacker News lists the certificate fix for iPads, Macs and other Apple devices too, but the AirDrop tests covered iPhones only.

The makers of BoringSSL, the open-source library that Apple's component is built on, say that only Apple's integration is affected and that others who use the library need do nothing.

## What a person can do

- Install the update on every device signed in to the same Apple Account, not only on the phone. Calif says that one weak device endangers the others.
- On a device that cannot be updated, set AirDrop to Receiving Off. Calif says that this also helps if a key was stolen earlier.
- Decline an AirDrop request that was not expected, even if the name looks familiar.
- Lockdown Mode, an iPhone setting for extra protection, made the phone ask first in Calif's test. The request could still look as if it came from the person's own device or from a contact.

## What is disputed or not known

Apple's notice does not mention AirDrop. Calif has withheld the three exploits that followed the opening of the file, so others cannot check that part yet.

What the separate bug allows is not clear. Calif names it among the ways to get the two records; The Hacker News understands it as a way to deliver a file without a tap.

## Sources

- Calif, [AirDrop Me If You Can](https://calif.io/research/airdrop), by Stefan Esser, 24 December 2026.
- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21 December 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21 December 2026.
- The Hacker News, [iOS Certificate Flaw Could Let Nearby Attackers Force iPhones to Open AirDrop PDFs Without a Tap](https://thehackernews.com/2026/12/researchers-exploit-ios-certificate.html), 25 December 2026.
- BoringSSL, [Apple Advisory: December 21, 2026 (BoringSSL Not Affected)](https://boringssl.googlesource.com/boringssl/+/refs/heads/main/docs/advisories/2026-12-21.md), 21 December 2026.
- Apple, [Use AirDrop to send items to nearby Apple devices](https://support.apple.com/en-in/guide/iphone/-iphcd8b9f0af/ios), read on 28 December 2026.
