---
title: "ThreatFabric details Bazuka, Android malware that hides behind a picture of the home screen"
date: 2026-11-18
categories: ["malware"]
params:
  source: "ThreatFabric"
  link: "https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html"
  what: "ThreatFabric found Bazuka in late October while investigating a card-relay app: a dropper, a core and 23 modules that log keystrokes, capture the lock screen PIN or pattern, read SMS and one-time codes, swap crypto wallet addresses in the clipboard and relay contactless card data. Using the accessibility service, it turns off Google Play's protection component and switches on Wireless debugging to grant itself more access. It can hide what it does behind a screenshot of the home or lock screen."
  why: "The victim first installs an app from a download page, lured by themes such as adult content; once it is given the accessibility service, the malware grants its own permissions."
  disputed: "ThreatFabric names no targeted banks or countries and gives no victim count. Settings in its dropper builder are meant to help the app pass Google Play's review, which ThreatFabric reads as its authors' intention to use Google Play, but it saw no sign that this has happened."
---
