---
title: "LANDFALL spyware targeted Samsung Galaxy phones through a flaw in image handling"
date: 2025-11-07
categories: ["spyware", "flaws"]
params:
  head: "LANDFALL: spyware aimed at Samsung Galaxy phones"
  source: "Unit 42, Palo Alto Networks"
  link: "https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/"
  source2: "TechCrunch"
  link2: "https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/"
  what: "Palo Alto Networks' Unit 42 found Android spyware sent in malformed image files that used a Samsung flaw, patched in April 2025. Samples date from July 2024. Its code points to recording, location, photo and message theft. Delivery may have needed no tap; this is unconfirmed."
  why: "The flaw was in Samsung's own image library, and the fix reached phones only through a security update."
  disputed: "Unit 42 has not attributed it to any vendor or government. The developer and the number of victims are unknown."
---

## Background

Phones decode images automatically, for example to show a preview in a chat, so a flaw in an image library can let a crafted picture run code. In August 2025 Apple fixed CVE-2025-43300, a flaw in its handling of DNG images, a raw photo format, that attackers had reportedly exploited; an exploit chain involving Apple devices and WhatsApp drew attention that month. Looking for samples of that iOS exploit, researchers at Palo Alto Networks' Unit 42 found something else.

## What happened

On 7 November 2025 Unit 42 published its analysis of LANDFALL, Android spyware built for Samsung Galaxy phones. It was hidden in malformed DNG image files that exploited CVE-2025-21042, a flaw in Samsung's image processing library. The files had been uploaded to VirusTotal, a malware-scanning service, through 2024 and early 2025; the earliest date from July 2024. Their names, such as "WhatsApp Image 2025-02-10 at 4.54.17 PM.jpeg", suggest they were sent through WhatsApp. Unit 42 found no unknown flaw in WhatsApp itself.

The flaw was exploited in the wild before Samsung fixed it in April 2025, following reports of attacks. In September 2025 Samsung fixed a second flaw in the same library, CVE-2025-21043. Unit 42 calls LANDFALL commercial-grade. The part it analysed, a loader, can collect details of the device and SIM and load further components; its code points to recording the microphone and calls, tracking location, and taking photos, contacts, call history, messages, files and browsing history. Unit 42 did not obtain the later stages, so these capabilities are read in the code, not all seen working.

## Who is affected

Samsung Galaxy phones. The spyware's code names the Galaxy S22, S23 and S24 series, the Z Fold4 and the Z Flip4. Itay Cohen of Unit 42 told TechCrunch that the flaw may also have been present on other Galaxy models and affected Android 13 to 15. VirusTotal data point to possible targets in Iraq, Iran, Turkey and Morocco; Turkey's national CERT, USOM, listed IP addresses of LANDFALL's servers as malicious. Unit 42 describes it as targeted activity in the Middle East, and Cohen called it a precision attack on specific people, not mass-distributed malware.

## What a person can do

Unit 42 says that the flaw has been patched since April 2025, so there is no ongoing risk to current Samsung users, and that the September 2025 fix adds protection against this kind of attack.

## What is disputed or not known

Unit 42 could not attribute LANDFALL to a known spyware vendor or government. It notes that its servers and domain patterns resemble those of Stealth Falcon, a group previously seen targeting people in the Middle East, and that the spyware calls itself "Bridge Head", a name several spyware companies use for their loaders, but says neither is a direct link. Whether delivery needed no tap from the victim is not confirmed: Unit 42 says it possibly involved zero-click delivery. Who developed the spyware and how many people were targeted are not known. Samsung did not respond to TechCrunch.

## Sources

- Unit 42, Palo Alto Networks, [LANDFALL: New Commercial-Grade Android Spyware in Exploit Chain Targeting Samsung Devices](https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/), 7 November 2025.
- TechCrunch, ['Landfall' spyware abused zero-day to hack Samsung Galaxy phones](https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/), 7 November 2025.
