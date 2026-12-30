---
title: "Google removes apps carrying a data-collecting SDK estimated on 60 million devices"
date: 2022-04-06
categories: ["data"]
params:
  head: "Measurement Systems SDK: Google removes apps with it"
  source: "SiliconANGLE (on the AppCensus findings)"
  link: "https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/"
  source2: "Bitdefender"
  link2: "https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies"
  what: "Researchers at AppCensus found an SDK from Panama's Measurement Systems in Google Play apps, taking phone numbers, email addresses and GPS data and able to read the clipboard. Apps with it were estimated on at least 60 million devices. Google removed dozens in March 2022."
  why: "Ordinary apps, including prayer and speed-trap apps, carried this code, and its maker paid developers to include it."
  disputed: "Reports tied the company to a US defence contractor through corporate records and web registrations. Measurement Systems called this false and denied any such link."
---

## Background

Many apps include software development kits (SDKs), code from other companies that adds features or earns money. Some SDK makers pay app developers to include their code and then collect data from the apps' users. The users usually cannot see which SDKs an app carries.

## What happened

Serge Egelman of the International Computer Science Institute and the University of California, Berkeley, and Joel Reardon of the University of Calgary, who run the app analysis company AppCensus, found an SDK in Android apps on Google Play that collected users' data for Measurement Systems S. de R.L., a company based in Panama. They told Google, US privacy regulators and The Wall Street Journal, which reported the findings on 6 April 2022.

According to SiliconANGLE's summary of the reports, the SDK collected phone numbers, email addresses, GPS location and phone identifiers. It could also collect what was in the clipboard, such as passwords, when copy and paste was used, and scan parts of the phone's storage, including files in WhatsApp's downloads folder. Bitdefender, citing AppCensus, adds IMEI codes and the names of Wi-Fi networks, and notes that different apps carried different implementations of the SDK, so the data varied from app to app. The Journal reported that Measurement Systems paid developers around the world to include the SDK, and told them it particularly wanted data from the Middle East, Central and Eastern Europe and Asia.

Reardon wrote that a database linking people's real email addresses and phone numbers to their precise location history could be used to look up a person's movements from their phone number or email, and to target journalists, dissidents or political rivals.

After the researchers' report, Google removed the apps carrying the SDK from Google Play on 25 March 2022. A Google spokesperson said they could return if the SDK was removed.

## Who is affected

Users of the Android apps that carried the SDK. They included several Muslim prayer apps downloaded more than 10 million times, an app that detects speed traps on highways, and other popular apps; Bitdefender writes that the researchers identified 11 apps, while SiliconANGLE reports that Google removed dozens. Apps with the SDK were estimated to be installed on at least 60 million Android devices.

## What a person can do

The sources give no specific steps. Bitdefender notes that Google's removal of the apps from its store does not stop the collection on phones where they are still installed.

## What is disputed or not known

The reports tied Measurement Systems, through corporate records and web registrations, to a defence contractor in Virginia that does cyber intelligence, network defence and intelligence interception work for US national security agencies. AppCensus found that the company's domain was registered by VOSTROM Holdings, a Virginia company that also registered Packet Forensics, as Bitdefender quotes. Measurement Systems said the accusations were false and that it has no links to US defence contractors. The US Defense Department said, in response to the report, that it buys publicly and commercially available data to inform its analysis of foreign threats. Who received the collected data is not established in the sources.

## Sources

- SiliconANGLE, [Google removes Android apps with spyware linked to US security agencies](https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/), 6 April 2022.
- Bitdefender, [Google Removes Spying Apps from Store; Data Possibly Collected by US Agencies](https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies), 8 April 2022.
