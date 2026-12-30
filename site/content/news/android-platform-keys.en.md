---
title: "Phone makers' platform signing keys were found signing Android malware"
date: 2022-12-01
categories: ["malware", "flaws"]
params:
  head: "Android malware signed with phone makers' platform keys"
  source: "BleepingComputer (on Google's Android partner report)"
  link: "https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/"
  source2: "The Register"
  link2: "https://www.theregister.com/2022/12/05/compromised_android_keys/"
  what: "Google's Android security team listed ten malware samples signed with leaked platform keys, the keys that can give an app system-level access. Keys of Samsung, LG, Revoview and MediaTek were among those identified; the owners of some others were not."
  why: "An app signed with such a key can ask for the same privileges as the system, with wide access to data on the phone."
  disputed: "Google said phone makers had acted to protect users and that it saw no sign of this malware on Google Play. Reports at the time said some of the leaked keys were still being used to sign apps."
---

## Background

Every Android phone maker signs the core of its system with a key of its own, its platform certificate. Google's alert explains that this certificate signs the "android" application on the system image, which runs with a highly privileged user ID, android.uid.system, and holds system permissions, including permissions to access user data. Any other app signed with the same certificate can ask to run with that same ID and so get the same level of access. BleepingComputer adds that such privileges include managing ongoing calls, installing or deleting apps and gathering information about the device.

## What happened

Łukasz Siewierski, a reverse engineer on Google's Android security team, found malware signed with platform certificates of several Android device makers. His report, filed in the Android Partner Vulnerability Initiative's issue tracker and public by 1 December 2022, listed ten malware samples with their SHA-256 hashes and the certificates used to sign them.

By searching VirusTotal for the hashes, BleepingComputer found that some of the certificates belonged to Samsung Electronics, LG Electronics, Revoview and MediaTek. The owners of the others could not be determined. Security companies on VirusTotal detected the samples as ad-showing trojans, information stealers, Metasploit and droppers, which can install further malware. BleepingComputer published the ten samples' package names.

Google's report asked every affected maker to replace the certificate with a new set of keys, to investigate how it leaked, and to sign as few apps as possible with the platform certificate, so that replacing it would cost less if it happened again.

## Who is affected

The report concerns Android devices whose makers' platform certificates were among the ten. The sources do not say which device models, how many phones, or where the samples were found: in an app store, on third-party sites, or in targeted attacks. Google told both outlets there was no sign that the malware was or had been on Google Play.

## What a person can do

Google advised users to make sure they run the latest version of Android. It said phone makers had put protections in place for their users, that its Build Test Suite, which scans system images, detects the compromised keys, and that Google Play Protect detects the malware. Mishaal Rahman, quoted by The Register, warned that an app cannot be trusted to come from the real maker if that maker's platform certificate leaked, and advised against installing such apps from third-party sites, outside Google Play or the maker's own trusted store.

## What is disputed or not known

How the certificates came to sign malware is not known: BleepingComputer wrote that there was no information on whether attackers stole them or someone with authorised access signed the apps. Google said all affected parties had been informed and had taken steps to limit the impact on users. BleepingComputer found, however, that at least Samsung's leaked certificate was still being used to sign apps, and The Register reported that as of 1 December some of the leaked certificates were still in use for signing.

## Sources

- BleepingComputer, [Samsung, LG, Mediatek certificates compromised to sign Android malware](https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/), 1 December 2022.
- The Register, [Google warns stolen Android keys used to sign info-stealing malware](https://www.theregister.com/2022/12/05/compromised_android_keys/), 5 December 2022.
