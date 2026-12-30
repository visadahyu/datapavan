---
title: "ThreatFabric details Bazuka, Android malware that hides behind a picture of the home screen"
date: 2026-11-18
categories: ["malware"]
params:
  head: "Bazuka: Android malware behind a picture of the home screen"
  source: "ThreatFabric"
  link: "https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html"
  what: "ThreatFabric found Bazuka in late October while investigating a card-relay app: a dropper, a core and 23 modules that log keystrokes, capture the lock screen PIN or pattern, read SMS and one-time codes, swap crypto wallet addresses in the clipboard and relay contactless card data. Using the accessibility service, it turns off Google Play's protection component and switches on Wireless debugging to grant itself more access. It can hide what it does behind a screenshot of the home or lock screen."
  why: "The victim first installs an app from a download page, lured by themes such as adult content; once it is given the accessibility service, the malware grants its own permissions."
  disputed: "ThreatFabric names no targeted banks or countries and gives no victim count. Settings in its dropper builder are meant to help the app pass Google Play's review, which ThreatFabric reads as its authors' intention to use Google Play, but it saw no sign that this has happened."
---

## Background

ThreatFabric, a Dutch mobile security company, studies banking trojans: malware that steals money or account access from phones. One growing kind, NFC relay malware, reads a victim's contactless bank card through the phone and relays its data to criminals elsewhere. ThreatFabric explains that such malware usually has a simple design: a reader app, a card-emulating app and a server between them.

## What happened

On 18 November 2026 ThreatFabric published its analysis of Bazuka, which it found in late October 2026 while investigating an incident involving an NFC relay app. What it expected to be a simple wrapper around an open-source project turned out to be a full malware framework: a dropper or downloader, a core, and 23 modules.

In the sample ThreatFabric could trace, the dropper's file name pointed to adult content as the lure, a theme it says is now common. The dropper asks the victim for permission to install apps from other sources, then installs the next stage, which loads the core and the modules the operators need. Criminals who attract victims, called traffers, set up landing pages with a pretext such as IPTV apps.

The core reports details of the device to the operators' server and waits for commands. It grants itself permissions through the accessibility service and through ADB, Android's debugging channel: it can open Settings, switch on Developer options and Wireless debugging, and capture the pairing code so that it can connect to the debugging service itself. It uses the accessibility service to turn off Google Play's protection component. It can show a screenshot of the home screen or lock screen on top of everything else on command, an overlay technique ThreatFabric says it had not seen before, and it can resist being uninstalled and erase its own data.

The modules include a keylogger that looks for card numbers, wallet addresses and passwords; capture of the lock screen PIN, password or pattern; reading, sending and deleting SMS messages and taking one-time codes; replacing BTC, ETH, TRC20 and SOL wallet addresses in the clipboard; reading contacts; location; photos, camera video and microphone audio; remote control and screen streaming; call forwarding and USSD requests; a proxy that routes others' traffic through the phone; and reading contactless bank cards. The operators' control panel, whose code was exposed without a login, includes AI language models that help operators score victims and manage infections.

## Who is affected

The report concerns Android phones. ThreatFabric does not say which banks, countries or how many people were targeted. It notes that the core looks for screen elements in Russian, English, Chinese and Japanese, and that it is already seeing the first attempts to use the framework in the wild.

## What a person can do

Neither source gives advice for users. The report shows that the infection it traced began with an app downloaded from a website, outside Google Play, which asked for permission to install other apps; that the malware then sought the accessibility service; and that it switches on Developer options and Wireless debugging by itself.

## What is disputed or not known

ThreatFabric could not obtain the stage that the dropper installs. It found settings in the control panel for building a dropper with minimal permissions, so that the app could more easily pass Google Play's review; it reads this as the authors' intention to distribute through Google Play but says it has seen no sign that this happened. It names no victims, banks or countries, and gives no count of infections.

## Sources

- ThreatFabric, [Bazuka: The Fraud Framework That Can Do It All](https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all), 18 November 2026.
- The Hacker News, [Bazuka Android Malware Uses Fake Screen Overlays to Hide Credential Theft and Device Control](https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html), 20 November 2026.
