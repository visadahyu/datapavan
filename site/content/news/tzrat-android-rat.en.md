---
title: "ESET finds TZRat, Android malware posing as Chrome that streams the screen without the usual consent"
date: 2026-12-01
categories: ["malware"]
params:
  head: "TZRat: Android malware posing as Chrome streams the screen"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET found TZRat, malware posing as the Chrome browser, on phones in Romania and the UAE in September and October 2026. Using the accessibility service, it turns on Developer options and Wireless debugging, reads the pairing code from the screen and pairs the phone with itself. It can then run commands as the system shell and stream the screen with the scrcpy tool, with no screen-capture prompt or icon, and it records keystrokes and the lock screen PIN or pattern."
  why: "Once paired, no further permission prompt appears. If the pairing succeeds, a device named tz-admin@android shows in the phone's Wireless debugging settings."
  disputed: "How TZRat reaches phones is unknown. ESET found no sign of it on Google Play and attributes it with medium confidence to a Chinese-speaking group; the Tianze Technology name in its code belongs to a real company whose name may be borrowed. Control panels of TZRat and of the DarkSword iOS exploit kit were hosted at the same IP address, but ESET says it found no solid proof of a link between the two."
---

## Background

Android Debug Bridge (ADB) is a developer tool for controlling a phone from a computer: installing apps, running shell commands and more. Since Android 11 it can work over Wi-Fi, but only after a one-time pairing that is meant to need a person: going through several menus, approving a prompt and typing a six-digit code shown on the phone into the computer. Separately, Android normally lets an app record the screen only after the user agrees in a dialog, and then shows a recording icon.

## What happened

On 1 December 2026 ESET published its analysis of TZRat, a remote access trojan built to steal financial information. ESET first received it on 22 September 2026 and saw another variant on devices in Romania (26 September and 3 October) and the UAE (27 September). It posed as the Chrome browser.

When opened, TZRat asks the user to turn on the accessibility service for it. Once that is granted, it covers the screen with a fake Chrome loading image and, underneath, works through Settings by itself: it taps "Build number" seven times to unlock Developer options, switches on Wireless debugging and accepts the confirmation, opens the pairing screen, reads the six-digit code and pairs the phone with itself, using a pairing library it carries. It carries a phrasebook of 38 languages for this and covers 12 Android interface versions.

Once paired, with no further permission prompt, it can run shell commands, tap the screen, grant itself the right to change protected settings so it can switch its accessibility access back on, and keep ADB listening on a fixed port that it relays to its operators. It runs scrcpy, an open-source screen-mirroring tool, through that channel, streaming the screen live without the usual consent dialog or recording icon. It accepts over 100 commands, including taking photos, recording the microphone, tracking location, logging keystrokes and capturing the lock screen PIN or pattern. It collects passwords typed into apps and can show phishing pages. It resists removal by taking device administrator rights and using the accessibility service to cancel uninstall attempts, and plays a silent sound so that Android keeps it running.

## Who is affected

Android phones on which a user installed the fake Chrome app and granted it the accessibility service. ESET found it in Romania and the UAE; ESET says that, given its range of languages and interface versions, no country or major brand is out of scope.

## What a person can do

ESET says TZRat has never been on Google Play, and that Google Play Protect, on by default on Android devices with Google Play services, protects against known versions. If the pairing succeeded, a device named tz-admin@android appears under Settings, Developer options, Wireless debugging, Paired devices. The Hacker News notes that, with no evidence that TZRat was ever on Google Play, users are tricked into installing it from elsewhere, for example through SMS phishing, malicious ads or social engineering, and that the exact way it is distributed is unknown.

## What is disputed or not known

ESET has not found how TZRat is distributed. It attributes TZRat with medium confidence to a Chinese-speaking group, because of Chinese strings in the code and the admin panel. The code refers to "Tianze Technology", a real company that does not appear to sell Android apps; ESET says the operators may be borrowing its name. TZRat admin panels and an admin panel of DarkSword, an iOS exploit chain used by several groups, were hosted at the same IP address on different ports in mid-2026, but ESET found no solid proof of a link. ESET thinks the server may use AI to guide the malware through unfamiliar screens, but has no evidence of this.

## Sources

- ESET, [Silent takeover: New Android malware secretly streams screens](https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/), 1 December 2026.
- The Hacker News, [New TZRat Android Malware Silently Hijacks Phones and Streams Victims' Screens](https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html), 2 December 2026.
