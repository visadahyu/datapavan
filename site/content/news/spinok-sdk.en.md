---
title: "SpinOk SDK with spyware features found in apps with 421 million downloads"
date: 2023-05-29
categories: ["data", "malware"]
params:
  source: "Doctor Web"
  link: "https://news.drweb.com/show/?i=14705"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/"
  what: "Doctor Web found a marketing SDK in 101 Google Play apps that could list and upload files and read or replace clipboard contents. It says a later version dropped these functions. BleepingComputer reports all but one of the ten most-downloaded listed apps were removed."
  why: "Code a developer adds for advertising can reach your files and clipboard, and the app itself gives no sign of it."
  disputed: "It is unclear whether app publishers knew what the SDK did. The 421 million figure is a total across all the apps, and some had the module only in certain versions."
---

## Background

App developers often add software development kits (SDKs) from other companies to their apps, for features or for money. Such code runs with the same access as the app it is in, and the user usually cannot see it. SpinOk was offered as a marketing SDK, meant to keep users interested in an app with mini games, tasks and promised prizes and prize draws.

## What happened

On 29 May 2023 the antivirus company Doctor Web reported that it had found spyware functions in this SDK, which it named Android.Spy.SpinOk. When it starts, the module contacts its server with many technical details of the device, including sensor data that can help it detect an emulator and change its behaviour to avoid researchers; for the same reason it ignores the device's proxy settings. The server returns web addresses that the module opens to show ad banners.

The module also gives the JavaScript code in those ad pages extra abilities: to list the files in chosen folders, check whether a file or folder exists, take a file from the device, and copy or replace what is in the clipboard. Doctor Web explains that this lets the module's operators obtain confidential information and files, for example files that the host app can access, by adding the right code to an ad page.

Doctor Web found the module, and several variants, in 101 apps on Google Play with at least 421,290,300 downloads in total, and told Google. The most downloaded included Noizz and Zapya, with at least 100 million installs each, and VFly, MVBit and Biugo, with at least 50 million each. In Zapya the module was present only from version 6.3.3 to 6.4, not in the current 6.4.1. SecurityWeek reported that Google had removed some of the apps.

On 15 September 2023 Doctor Web added that SpinOk had contacted it to review the functions that caused the detection, and that SpinOk then released version 2.4.2 of the module, which does not have the spyware functions.

## Who is affected

Android users of the apps that carried the module, from Google Play. Doctor Web says some still carried it at the time of its report, others had it only in certain versions, and some had been removed from Google Play. Its full list of the 101 apps is linked from its report.

## What a person can do

The sources give no specific steps. Doctor Web's full list shows which apps carried the module, and in some cases which versions, as with Zapya 6.3.3 to 6.4.

## What is disputed or not known

Whether the app developers knew what the SDK could do is not stated in the sources. Doctor Web describes what the module could do, not how often its operators used these functions or what was taken. The 421 million figure is the total of the apps' downloads, and some apps carried the module only in some versions, so it is not a count of affected phones. Doctor Web says SpinOk's version 2.4.2 is free of these functions.

## Sources

- Doctor Web, [Android apps containing SpinOk module with spyware features installed over 421,000,000 times](https://news.drweb.com/show/?i=14705), 29 May 2023, updated 15 September 2023.
- BleepingComputer, [report on the SpinOk apps on Google Play](https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/), May 2023.
- SecurityWeek, [Spyware Found in Google Play Apps With Over 420 Million Downloads](https://www.securityweek.com/spyware-found-in-google-play-apps-with-over-420-million-downloads/), 31 May 2023.
