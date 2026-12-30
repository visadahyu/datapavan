---
title: "Keenadu backdoor found in validly signed Android tablet firmware"
date: 2026-02-17
categories: ["malware"]
params:
  head: "Keenadu backdoor in validly signed Android tablet firmware"
  source: "Kaspersky Securelist"
  link: "https://securelist.com/keenadu-android-backdoor/118913/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/"
  what: "Kaspersky found a backdoor built into firmware of Alldocube and other, unnamed tablets, in images with valid signatures and some over-the-air updates. It gives remote control and is mainly used for ad fraud. Kaspersky counted 13,715 users who met it or its modules."
  why: "A valid signature did not mean the firmware was clean: the researchers think the code was added while it was being built."
  disputed: "Alldocube earlier acknowledged malware in one model and later issued firmware Kaspersky found clean. Google says the affected Play apps were removed and Play Protect blocks known versions."
---

## Background

Android firmware, the software a device ships with, is signed by its maker so that the device accepts only genuine updates. In April 2025 Kaspersky had reported a version of the Triada backdoor hidden in the firmware of counterfeit Android devices. Looking for similar threats, its researchers found a new one, which they named Keenadu.

## What happened

On 17 February 2026 Kaspersky's Securelist published its analysis. Keenadu sits in libandroid_runtime.so, a core Android library, and from there loads a copy of itself into every app that starts on the device. It is a multi-stage loader that gives its operators unrestricted remote control. In several cases the infected firmware arrived as an over-the-air (OTA) update.

Kaspersky confirmed the backdoor in public firmware of Alldocube tablets, after users had reported suspicious network queries. In the iPlay 50 mini Pro, firmware dated 18 August 2023 and every later version it checked were infected, including those released after Alldocube's public statement about malware in one model. All the images carried valid digital signatures. Kaspersky reasons that compromising an update server would not have been enough, since an attacker would also need the private signing keys; it concludes that the code was most probably added while the firmware was being built, through a malicious library placed in the firmware's source code under a name made to look like a MediaTek component. It calls this a supply chain attack and says the makers may not have known.

The payloads Kaspersky obtained hijack the search engine in the browser and send the search queries typed in Chrome's address bar to the attackers, earn money from app installs, and secretly click on ads. Keenadu was also found built into system apps on some devices, including a face recognition service and a launcher; in other apps; and, as a clicker module, in smart camera apps on Google Play that had been downloaded more than 300,000 times. Kaspersky found a link between Keenadu and the BADBOX botnet, which downloaded the Keenadu loader, though it believes the two are separate botnets. It also confirmed links between BADBOX, Triada and Vo1d, but says these links do not by themselves show that Keenadu and Triada are directly connected.

## Who is affected

Owners of tablets with infected firmware: Kaspersky found the backdoor in Alldocube devices and, by its data, in tablets of other makers, which it notified but does not name. It counted 13,715 users worldwide who had encountered Keenadu or its modules, most in Russia, Japan, Germany, Brazil and the Netherlands. Users have complained of intrusive ads and unexplained sounds on infected tablets.

## What a person can do

Kaspersky says the infected library cannot be removed with Android's normal tools without stopping the device from starting. It advises checking for a firmware update, since a clean version may already exist, and then checking the device with a reliable security product; installing clean firmware yourself if the maker offers none, knowing that this can make the device unusable; and stopping use of the device until the firmware is replaced. If a system app is infected, it suggests switching to an alternative app or avoiding that function. An infected app installed by the user can simply be uninstalled.

## What is disputed or not known

Alldocube had earlier acknowledged malware in one of its tablet models without saying which malware or how. It later issued new firmware and asked Kaspersky to check it, and Kaspersky confirmed that those versions were not infected. Kaspersky alerted Google to the infected Play apps, and Google removed the malware. Kaspersky says Keenadu is used mainly for ad fraud for now, but does not rule out that it may later be used to steal credentials. The names of the other affected makers are not known.

## Sources

- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17 February 2026.
- BleepingComputer, [report on the Keenadu backdoor in Android firmware and Google Play apps](https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/), February 2026.
