---
title: "Google Play had 215 malicious apps with about 10 million installs, Zscaler reports"
date: 2026-12-17
categories: ["malware"]
params:
  head: "Google Play had 215 malicious apps, Zscaler reports"
  source: "Zscaler ThreatLabz"
  link: "https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/"
  what: "Researchers at the security company Zscaler found 215 malicious apps on Google Play, installed about 10 million times in all between July 2025 and June 2026, and reported them to Google, the company said on 17 December. Most were adware or versions of the malware family Joker. In some cases, the people behind Anatsa, a banking malware, first published a harmless app and made it malicious later with an update. The report also describes attackers trying out AI to write malware, to build the web pages that offer it, and to work out what to do on an infected phone."
  why: "A listing in the official store does not prove that an app is safe, and an app that was harmless when you installed it can change with an update. The report names none of the 215 apps, so you cannot use it to check your own phone. What you can check is the access your apps have. The report counts accessibility access, reading notifications, SMS, displaying over other apps and installing other apps among the high-risk kinds."
  disputed: "Zscaler sells security products to organisations, and its figures on blocked malware come from its own cloud service, not from all Android phones. No answer from Google to this report was found in the sources. The AI cases are early ones: the report itself speaks of experiments, and its finding on the malware BTMOB rests on one sample."
---

## Background

ThreatLabz is Zscaler's research team. Its report of November 2025 counted 239 malicious apps on Google Play. Two different sets of numbers are in the new report. One is the count of apps on Google Play, from July 2025 to June 2026. The other is traffic that Zscaler blocked for its customers, from September 2025 to August 2026.

In that traffic, blocked Android malware fell by 26.1% from the year before, to nearly 22 million transactions. Activity tied to financial fraud rose by 176.5%.

## What happened

On Google Play, the report found:

- **Joker,** 45.1% of the threats. Its operators publish many apps through developer accounts they have acquired. Some versions carried hidden code that takes sign-in codes. Many Joker apps were taken down sooner than in earlier years.
- **Adware,** 39.5%, but with the most installs: over 6 million.
- **Apps classed as FakeApp,** with over 1.4 million installs.
- **Anatsa,** with about 1 million installs from relatively few apps. In some cases the first version could not use the internet. An update added that permission, and the app could then download its malicious part.

Of the 215 apps, 62.3% were in the Tools category. Others were listed under Personalization, Photography and Communication.

The report gives four examples of AI in use:

- One sample of BTMOB, a malware for remote control that is rented out to criminals, asked a server which AI models and device control tools were available. ThreatLabz reads this as its developers exploring the idea.
- Gangsta RAT, spread in Latin America through apps posing as banking and fraud protection services, appears to have been written partly with AI coding tools.
- Hundreds of web pages made with AI tools, from fake betting to banking malware, offered Android apps for download.
- PromptSpy, which ESET described in February 2026, sends Google's Gemini a description of the screen and follows its instructions to keep itself from being closed. ESET had not seen it on its users' devices and said that it might be only a proof of concept. It did not rule out real use, though: it found a website that had probably offered the malware, and the campaign seems aimed mainly at people in Argentina.

## Who is affected

The report is about Android, both apps from Google Play and apps installed from web pages. The United States (30.4%) and India (24.8%) together make up more than half of the malware activity Zscaler observed, followed by Mexico. These shares describe the traffic Zscaler sees, not the risk of each Android user in a country.

## What a person can do

Zscaler's advice is written for organisations. Applied to one person's phone, it comes to this:

- In Android's settings, look at which apps have accessibility access, can read notifications, can display over other apps or can install other apps, and which have the SMS permission. Take it away where the app does not need it.
- Look again when an app you already have asks for one of these after an update.
- Do not install apps from links in SMS, WhatsApp or Telegram messages, from ads or from websites you do not know.
- Be wary of a page that tells you which Android settings to change after a download, and of messages about reward points, bank alerts, refunds or taxes that press you to act.

ESET adds that Google Play Protect, on by default on devices with Google Play services, protects against the known versions of PromptSpy.

## What is disputed or not known

The report does not say whether all 215 apps have been removed. The number of installs does not show how many people were harmed.

## Sources

- Zscaler ThreatLabz, [ThreatLabz 2026 Mobile Report: How AI Is Reshaping Android Malware](https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware), 17 December 2026.
- Help Net Security, [Cybercriminals find new ways to weaponize AI in Android malware](https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/), 24 December 2026.
- ESET, [PromptSpy ushers in the era of Android threats using GenAI](https://www.welivesecurity.com/en/eset-research/promptspy-ushers-in-era-android-threats-using-genai/), 19 February 2026.
- Zscaler ThreatLabz, [Industry Attacks Surge, Mobile Malware Spreads: The ThreatLabz 2025 Mobile, IoT & OT Report](https://www.zscaler.com/blogs/security-research/industry-attacks-surge-mobile-malware-spreads-threatlabz-2025-mobile-iot-ot), 5 November 2025.
