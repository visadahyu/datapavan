---
title: "Google fixes a Chrome flaw already exploited in attacks, in version 157.0.8103.50"
date: 2026-11-09
categories: ["flaws"]
params:
  head: "Chrome 157.0.8103.50 fixes a flaw already used in attacks"
  source: "Google Chrome Releases"
  link: "https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html"
  source2: "SOCRadar"
  link2: "https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/"
  what: "Google said it is aware that an exploit exists in the wild for CVE-2026-125350, a use-after-free flaw in Chrome's XML handling, and fixed it on 9 November in Chrome 157.0.8103.50, including Chrome for Android. The US agency CISA added it to its list of exploited flaws on 10 November."
  why: "Other browsers built on Chromium carry the vulnerable code until their own makers ship the fix."
  disputed: "Google has not said who was attacked or how the exploit is delivered, and it may keep the bug's details restricted until most users have updated."
---

## Background

A zero-day is a flaw that attackers use before a fix is available. Chrome, like other browsers, processes XML documents and can transform them with XSLT stylesheets. A use-after-free is a memory bug: the program keeps using memory after releasing it, which can let an attacker who controls what fills that memory corrupt the browser's state, as SOCRadar explains.

## What happened

On Monday 9 November 2026 Google updated Chrome's stable channel to 157.0.8103.50/.51 for Windows and Mac and 157.0.8103.50 for Linux, with nine security fixes. One of them, CVE-2026-125350, is rated High and described only as a "use after free in XML". Google wrote: "Google is aware that an exploit for CVE-2026-125350 exists in the wild." The flaw was reported by two parties, the release note says, the second anonymously on 6 November.

The same day Google released Chrome 157.0.8103.50 for Android, rolling out on Google Play over the following days; Google says Android releases contain the same security fixes as the matching desktop releases unless noted otherwise.

SOCRadar, a threat intelligence company, reported on 11 November that the US Cybersecurity and Infrastructure Security Agency (CISA) added the flaw to its catalogue of known exploited vulnerabilities on 10 November, with 24 November as the deadline for US federal civilian agencies to fix it. It called the flaw the eighth Chrome zero-day exploited in 2026. Reading Chromium's public fix, SOCRadar traces the bug to Chrome's bundled copy of libxslt, the library that applies XSLT stylesheets; Google has not confirmed that reading.

## Who is affected

Chrome before 157.0.8103.50 on Android, Windows, Mac and Linux, and before 156.0.8078.96 on the Extended Stable channel for Windows and Mac. SOCRadar notes that the first builds of Chrome 157, released on 3 November as 157.0.8103.38/.39, are still vulnerable. Every browser built on Chromium carries the vulnerable code until its maker ships the fix: SOCRadar reports that Vivaldi shipped desktop and Android updates dated 10 November, while Microsoft, Brave and Opera had not then publicly tied a release to this flaw.

## What a person can do

Update Chrome to 157.0.8103.50 or later; on Android, through Google Play. SOCRadar notes that Chrome downloads updates in the background but the fix only takes effect after the browser is restarted. People using another Chromium-based browser should check that browser maker's release notes rather than assume a recent version includes the fix.

## What is disputed or not known

Google has not named the attackers, their targets or the scale of the attacks, and has not explained how the exploit is delivered. SOCRadar says crafted web content is the most likely route but calls that an inference, and notes that Google has not said whether the attacks combined this flaw with a second one to escape Chrome's sandbox. Google says access to bug details may stay restricted until most users have updated, and longer if the bug sits in a third-party library that other projects use and have not yet fixed; SOCRadar reported that no fix of the upstream libxslt library had been released as of 11 November. Whether other software that embeds libxslt has the same flaw has not been confirmed.

## Sources

- Google Chrome Releases, [Stable Channel Update for Desktop](https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html), 9 November 2026.
- SOCRadar, [CVE-2026-125350: Google Fixes Exploited Chrome XML Zero-Day](https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/), 11 November 2026.
- Google Chrome Releases, [Chrome for Android Update](https://chromereleases.googleblog.com/2026/11/chrome-for-android-update_01533302390.html), 9 November 2026.
