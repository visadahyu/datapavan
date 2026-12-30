---
title: "FBI warns of BADBOX 2.0: millions of home devices infected, some before purchase"
date: 2025-06-05
categories: ["malware"]
params:
  head: "BADBOX 2.0: FBI warns of millions of infected home devices"
  source: "FBI Internet Crime Complaint Center"
  link: "https://www.ic3.gov/PSA/2025/PSA250605"
  source2: "Google"
  link2: "https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/"
  what: "The FBI said millions of devices such as TV boxes and projectors joined the BADBOX 2.0 botnet through software set up before sale or apps required at setup. Google, which says the botnet infected over 10 million uncertified Android devices, sued the operators."
  why: "Such software can be there before you unbox a device, and infected devices end up in proxy services that criminals use."
  disputed: "Google's claims about the operators are allegations in its lawsuit."
---

## Background

BADBOX was first made public in 2023: Android devices sold with backdoor malware already on them. HUMAN Security's Satori researchers and partners disrupted it, and part of its infrastructure was taken down by the German government in December 2024. On 5 March 2025 HUMAN reported a successor, BADBOX 2.0, which it called the largest botnet of infected connected TV devices ever uncovered.

## What happened

HUMAN found that BADBOX 2.0 starts with a backdoor on low-cost consumer devices, which lets the operators load fraud modules remotely. The backdoor arrives in three ways: preinstalled on the device, fetched from a command server when the device first starts, or downloaded by users from third-party app marketplaces. The operators used the devices for ad fraud, through hidden ads and hidden browser windows, for click fraud, and as residential proxies, selling access to a device's IP address without its owner's permission. HUMAN noted that the operators can push any code they choose to the devices. It identified more than one million infected devices.

On 5 June 2025 the FBI's Internet Crime Complaint Center issued a public service announcement. It warned that criminals gain access to home networks through compromised devices such as TV streaming boxes, digital projectors, aftermarket car infotainment systems and digital picture frames, either because the device came with malicious software before purchase or because it downloaded required apps with backdoors, usually during setup. The FBI said the botnet consists of millions of infected devices, that most of them were made in China, and that infected devices can become part of residential proxy services used for criminal activity.

On 17 July 2025 Google said it had sued the botnet's operators in federal court in New York. It said BADBOX 2.0 had compromised over 10 million uncertified devices running the Android Open Source Project, which lacks Google's security protections, and that it had updated Google Play Protect to block BADBOX-associated apps automatically. The Hacker News reports that the suit is against 25 unnamed individuals or entities in China.

## Who is affected

HUMAN says the infected devices are lower-priced, off-brand, uncertified tablets, TV boxes, projectors and similar devices running the Android Open Source Project, not Android TV OS devices or Play Protect certified Android devices. It saw traffic linked to BADBOX 2.0 from 222 countries and territories; more than a third of the infected devices it observed were in Brazil, followed by the United States, Mexico and Argentina.

## What a person can do

The FBI lists signs that may point to an infected device: a device that requires Google Play Protect to be turned off, a generic TV streaming device advertised as unlocked or able to show free content, a device from an unrecognisable brand, an Android device that is not Play Protect certified, suspicious app marketplaces, and unexplained internet traffic. It urges people to check the devices on their home network and to consider disconnecting suspicious ones, to avoid apps from unofficial marketplaces that advertise free streaming, and to keep software and firmware up to date.

## What is disputed or not known

The FBI notes that one indicator alone does not prove malicious activity. The claims about the operators are Google's allegations in its lawsuit, not findings of a court. The counts differ by source and date: more than one million devices in HUMAN's report of March 2025, more than 10 million in Google's announcement of its lawsuit in July 2025.

## Sources

- FBI Internet Crime Complaint Center, [Home Internet Connected Devices Facilitate Criminal Activity (I-060525-PSA)](https://www.ic3.gov/PSA/2025/PSA250605), 5 June 2025.
- Google, [We're taking legal action against the BadBox 2.0 botnet](https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/), 17 July 2025.
- HUMAN Security, [HUMAN Exposes BADBOX 2.0 Scheme Infecting 1 Million Off-Brand Android Open Source Project Devices](https://finance.yahoo.com/news/human-exposes-badbox-2-0-110000595.html), press release, 5 March 2025.
- CSO Online, [Badbox Android botnet disrupted through coordinated threat hunting](https://www.csoonline.com/article/3840157/badbox-android-botnet-disrupted-through-coordinated-threat-hunting.html), 6 March 2025.
- The Hacker News, [BADBOX 2.0 Botnet Infects 1 Million Android Devices for Ad Fraud and Proxy Abuse](https://thehackernews.com/2025/03/badbox-20-botnet-infects-1-million.html), 18 March 2025.
- heise online, [Badbox 2.0: One million infected devices in the botnet](https://www.heise.de/en/news/Badbox-2-0-One-million-infected-devices-in-the-botnet-10327412.html), 25 March 2025.
- The Hacker News, [Google Sues 25 Chinese Entities Over BADBOX 2.0 Botnet Affecting 10M Android Devices](https://thehackernews.com/2025/07/google-sues-25-chinese-entities-over.html), 18 July 2025.
