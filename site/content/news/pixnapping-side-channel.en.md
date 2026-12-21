---
title: "Pixnapping: an Android app with no permissions could read other apps' screens"
date: 2025-10-13
categories: ["flaws"]
params:
  source: "Pixnapping researchers"
  link: "https://www.pixnapping.com/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/"
  what: "University researchers showed that a malicious app with no permissions can rebuild what other apps display, pixel by pixel, including two-factor codes, on Pixel 6 to 9 and Galaxy S25 phones. Google's September 2025 patch was bypassed, and a further fix was planned."
  why: "It needs no permission, so a permission list would not reveal it. The researchers say they do not know if real attacks use it."
  disputed: "Google told The Register, as the researchers report, that it would issue an additional patch in the December 2025 Android security bulletin. Whether real attacks use the technique is not known."
---

## Background

On Android, an app is not supposed to see what other apps show on the screen unless the user lets it, for example by granting screen recording. A side channel is an indirect way of learning secrets, such as measuring how long an operation takes. The researchers behind Pixnapping had earlier found GPU.zip, a side channel in graphics hardware that leaks information about what is being drawn.

## What happened

Researchers from the University of California, Berkeley, the University of Washington, the University of California, San Diego and Carnegie Mellon University published Pixnapping on 13 October 2025, with a paper for the ACM Conference on Computer and Communications Security that month. It is a class of attacks that lets a malicious Android app secretly read what other apps or websites display.

The malicious app opens the target app, for example Google Authenticator, so that its contents are drawn; lays semi-transparent windows over chosen pixels and uses Android's window blur feature on them; and times the drawing through the GPU.zip side channel to learn each pixel's colour, one at a time. Text recognition on the recovered pixels then rebuilds the content, as if the app had taken a screenshot it should not have. The researchers' paper gives the leakage rate as 0.6 to 2.1 pixels per second, enough to steal Google Authenticator's two-factor codes in under 30 seconds while hiding the attack from the user. The researchers recovered data from Gmail and Google Accounts in the browser and from Signal, Google Authenticator, Venmo and Google Maps.

The researchers told Google on 24 February 2025. Google rated the flaw High severity and assigned it CVE-2025-48561. Its patch in the September 2025 Android security bulletin limited how many activities an app can blur, but the researchers found a way around it, which Google also rated High. A Google spokesperson told The Register that the September patch "partially mitigates" the problem and that an additional patch would come in the December 2025 bulletin. Separately, the researchers found a way for an app to tell which other apps are installed, which Google rated Low and closed as "Won't fix (Infeasible)".

## Who is affected

The researchers demonstrated the attack on the Google Pixel 6, 7, 8 and 9 and the Samsung Galaxy S25, running Android 13 to 16. They have not confirmed whether other makers' devices are affected, but say the mechanisms it relies on are typically available in all Android devices. Any app can carry it out, even one with no permissions at all. Anything visible on the screen of the target app can be stolen; secrets that are stored but never shown cannot.

## What a person can do

The researchers' advice to users is to install Android security patches as soon as they are available. They know of no way for app developers to protect their users.

## What is disputed or not known

Whether Pixnapping is used in real attacks is not known; Google told The Register it had seen no evidence of exploitation in the wild. As of October 2025 no graphics chip maker had committed to fixing the GPU.zip side channel. One of the researchers told The Register that Google was still working on complete fixes and that the researchers did not know their status. Google's December 2025 Android security bulletin, read for this item, does not name CVE-2025-48561, so the sources read do not show under which identifier the further fix shipped or whether it closes the attack.

## Sources

- Pixnapping researchers, [Pixnapping Attack](https://www.pixnapping.com/), last updated 13 October 2025.
- Alan Wang and others, [Pixnapping: Bringing Pixel Stealing out of the Stone Age](https://www.pixnapping.com/pixnapping.pdf), the researchers' paper for ACM CCS 2025.
- BleepingComputer, [report on the Pixnapping attack](https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/), October 2025.
- The Register, [Android Pixnapping attack can capture app data like 2FA info](https://www.theregister.com/2025/10/13/android_pixnapping_attack_captures_2fa_codes/), 13 October 2025.
- Android, [Android Security Bulletin, December 2025](https://source.android.com/docs/security/bulletin/2025-12-01), published 1 December 2025.
