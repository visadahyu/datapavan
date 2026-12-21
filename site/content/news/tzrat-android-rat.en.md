---
title: "ESET finds TZRat, Android malware posing as Chrome that streams the screen without the usual consent"
date: 2026-12-01
categories: ["malware"]
params:
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET found TZRat, malware posing as the Chrome browser, on phones in Romania and the UAE in September and October 2026. Using the accessibility service, it turns on Developer options and Wireless debugging, reads the pairing code from the screen and pairs the phone with itself. It can then run commands as the system shell and stream the screen with the scrcpy tool, with no screen-capture prompt or icon, and it records keystrokes and the lock screen PIN or pattern."
  why: "Once paired, no further permission prompt appears. If the pairing succeeds, a device named tz-admin@android shows in the phone's Wireless debugging settings."
  disputed: "How TZRat reaches phones is unknown. ESET found no sign of it on Google Play and attributes it with medium confidence to a Chinese-speaking group; the Tianze Technology name in its code belongs to a real company whose name may be borrowed. Control panels of TZRat and of the DarkSword iOS exploit kit were hosted at the same IP address, but ESET says it found no solid proof of a link between the two."
---
