---
title: "UltraMob, spyware posing as phone support, was on Apple's App Store for six months"
date: 2026-11-30
categories: ["spyware", "malware"]
params:
  head: "UltraMob: spyware spent six months on Apple's App Store"
  source: "Osservatorio Nessuno"
  link: "https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html"
  what: "MySupport, an iPhone app that was on Apple's App Store for about six months in 2026, was commercial spyware, the Italian digital rights group Osservatorio Nessuno reported on 30 November. The group named the spyware UltraMob and attributes it to the Italian company Robco SpA. Once activated with a code, the iPhone app could record sound, follow the phone's location and copy contacts and photos. An Android version that could do more was offered on copies of the support pages of phone companies in Italy. Pages imitating a hospital and a lottery also pushed people to install the spyware."
  why: "Neither version got onto a phone by itself: a person had to install it and grant the access it asked for. So the warning sign is the request. Be wary of a support page or a caller that asks you to install an app from outside the store, turn off Play Protect, turn on accessibility access, run a shortcut or enter a code. The iPhone app also shows that a place in the official store does not prove that an app is safe."
  disputed: "The attribution to Robco is the researchers' own, drawn from shared servers, matching names and company records. Security Affairs reports that Robco and a related company, Makrovision, did not respond to messages; no answer from either was found in the sources. Apple said that it removed the app because hidden code gathered users' data against its rules. Security Affairs also reports that the researchers found no infected victims, and the sources do not say who used the spyware."
---

## Background

Osservatorio Nessuno, a non-profit run by volunteers, calls UltraMob low-cost spyware. Such spyware does not break in through flaws that nobody knows yet. It relies on a cover story that gets people to install it and approve its access. In April 2026 the group described another example from Italy, Morpheus, which was linked to a different company.

## What happened

The group began its research in February 2026. Apple was first contacted on 1 October, through a partner, and by the group's timeline it removed MySupport on 7 October. The report was published on 30 November 2026.

**On the iPhone,** MySupport presented itself as a tool for checking network coverage. An audio test asked the person to repeat numbers, which gave the app the microphone. Features for removing duplicate contacts and pictures gave it the contacts and the photo library. The spying started only after the person had run a shortcut (an automation for Apple's Shortcuts app) and entered a code for a "Pro" version. The researchers believe that the code went only to chosen people, perhaps by phone call or SMS. The last version, of 30 September, could also read WhatsApp chats through a flaw that was already public. That worked on iOS 26.0 to 26.6.1 and on a beta of iOS 27.0; Apple has since fixed the flaw.

**On Android,** the copied support pages offered an app called Smart Scan. In at least one case, The Hacker News reports, the instructions told people to turn off Google Play Protect, allow apps from unknown sources and grant accessibility access. With that access, the app gave itself further permissions behind a fake waiting screen. It could then:

- record sound and the screen, and take photos;
- read chats in WhatsApp, Telegram and Facebook Messenger when they were opened;
- collect browsing history and Gmail notifications;
- hide its app icon, use the name "Impostazioni" (Italian for "Settings"), and block attempts to remove it.

## Who is affected

The pages imitated the phone companies Very Mobile, TIM, Vodafone, WindTre, Lyca Mobile and Kena Mobile, the medical records page of the hospital Istituto Ortopedico Rizzoli, and the Lotto game. The report describes these names as imitated, not as involved. The pages were only in Italian, but the spyware also supports phones set to other languages, including English, French and Arabic.

Sensor Tower, which estimates downloads, puts MySupport below 5,000. That does not show how many people activated the spyware.

## What a person can do

The report recommends these checks to anyone who may have been a target:

- Think back: after a message, a call or a service outage, did anyone ask you to install software, open a link, run a shortcut or enter an activation code?
- In WhatsApp, Signal and Telegram, look at the list of linked devices or active sessions. End any you do not recognise, and change the app's PIN or password.
- In your Google account, sign out devices you do not recognise and turn on two-step verification.
- On Android, open Settings, then Accessibility, and see which downloaded apps are switched on there.
- On an iPhone, look in the Shortcuts app for shortcuts you did not create. Under Settings, Privacy & Security, see which apps can use the microphone, contacts, photos and location.
- Look at battery use for unfamiliar apps, or apps that look like part of the system, near the top of the list.

If something looks wrong, contact Osservatorio Nessuno or a support organisation you trust, and if you can, do not delete the app first: it helps the analysis.

## What is disputed or not known

The researchers believe that the store's publisher, MKV Srls, was a company that is now closed, used to keep the main companies' names out of view. Another company with the same name is active; the researchers do not mean that one. They could examine only one Android sample, the one styled as Very Mobile, and strongly believe that the other pages used the same spyware. The sources differ on the dates: The Hacker News, citing Sensor Tower, says that MySupport was published on 31 March 2026, while the oldest version in the researchers' list is from 2 April; Security Affairs notes that 404 Media dates the removal from the App Store to late September, not 7 October.

## Sources

- Osservatorio Nessuno, [UltraMob: Android and iOS Spyware framework](https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/), 30 November 2026.
- The Hacker News, [Commercial iPhone Spyware UltraMob Went Undetected on Apple's App Store for Six Months](https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html), 5 December 2026.
- Security Affairs, [UltraMob: Italian Spyware That Got Onto Apple's App Store](https://securityaffairs.com/204381/malware/ultramob-italian-spyware-that-got-onto-apples-app-store.html), 1 December 2026.
