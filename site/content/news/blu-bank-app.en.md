---
title: "Datapavan's lab: the Blu bank app read the clipboard when opened and contacted two marketing services"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  head: "Blu bank app read the clipboard when opened"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "On the project's own phone with Android 11, version 3.11.0.40 of Blu, the app of Bank Saman's digital bank, read the clipboard when it was opened; Android 11 shows no notice of this. While it was in use, it connected to WebEngage, a marketing-analytics service, and to AdTrace, an install-attribution service, beside the bank's own server. Its release build also carries development and test hosts and a crash-reporting setting that points to a development server, and its code can read device identifiers, location and contacts and checks for root, VPNs, emulators and accessibility services. These last points were read in its code, not seen running."
  why: "Anything copied before opening the app, such as a password or a one-time code, can be read by it, and Android 11 and older do not say so. Clearing the clipboard before opening it and keeping location and contacts refused limit what it can get; resetting the advertising ID limits what ad and marketing services can link across apps."
  disputed: "The bank was not asked, as Datapavan's published rule for an app's own behaviour says. The test covers one version on one phone on 12 November 2026; the current version, 3.12.0.43, was not tested."
---

## Background

Blu is the app of Blu Bank, a digital bank of Bank Saman. Datapavan studies how Android apps behave on a phone, and its rules for findings about other makers' apps (ADR 0064) say that an app's own behaviour, such as what it collects, where it sends it and what it checks on the phone, is published directly, whoever the maker is. This finding is of that kind, so the bank was not asked before publication.

## What happened

On 12 November 2026 the project tested version 3.11.0.40 of Blu (package com.samanpr.blu), installed from a file, on its own phone running Android 11. It looked twice: once when the app was opened, and once for about two minutes while it was in use. Network connections were read from the phone's own socket tables and, on the first look, from the project's network part; the app's use of the clipboard was read from Android's record of each app's access to protected operations. The app's installation file was also read on a computer, never run there.

What was seen:

- **The clipboard.** On the second look, Android's record dated Blu's last read of the clipboard to the moment it was opened; it did not read it again during the two minutes of use. Android 11 shows no notice when an app reads the clipboard. What Blu does with what it reads was not seen.
- **Two marketing services.** While in use, Blu connected to the bank's own server and to WebEngage, a marketing-analytics service, and AdTrace, an install-attribution service. A new connection to WebEngage opened in the same second as Blu lost focus, by Blu's own log. On the first look, in the two minutes after opening, it connected only to WebEngage. The contents of these connections are encrypted and were not read.

What was read in the code, and not seen running:

- the release build names two hosts on the bank's own domain whose names mark them as a development server and a test server;
- it holds a setting for Sentry, a crash-reporting service, that points to a host named as a development server; no connection to it was seen;
- the code, Blu's own or that of the libraries it carries, can read device identifiers, the advertising ID, the SIM's operator, location, contacts, the clipboard and the Wi-Fi network's name, and checks for root, a VPN, an emulator, app-modifying tools and accessibility services. This is what the code can do, not proof that it does it.

On the test phone, the camera, microphone, location, contacts and storage were not granted, so Android would have refused any read of location or contacts during the test.

## Who is affected

The finding concerns version 3.11.0.40 on one phone with Android 11. On 19 December 2026 Google Play's web store answered "not found" for the app's package in the three countries' stores checked, and the app's listing on Cafe Bazaar, an Android store, showed version 3.12.0.43, updated on 14 December 2026. That version was not tested.

## What a person can do

The project's findings page suggests: before opening Blu, copy something harmless so that nothing sensitive is left in the clipboard (some keyboards can also clear it), and on Android 12 and later, watch for the short message Android shows when an app reads what another app copied; keep the camera, location and contacts refused unless a feature you use needs them; reset or delete the phone's advertising ID in Android's settings; and install the app from the bank's own channel and keep it updated.

## What is disputed or not known

The bank was not asked, as ADR 0064 says for an app's own behaviour; an answer, if it gives one, will be quoted on the findings page. Not checked: the app's traffic after signing in and what any connection carried; versions other than 3.11.0.40; whether the code that reads identifiers, location or contacts is ever called; the app's signing certificate against one the bank publishes. The findings rest on one phone, one version and one day.

## Sources

- Datapavan, [Blu (bank app) 3.11.0.40: the clipboard, development hosts and marketing services](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md), 19 December 2026.
- Cafe Bazaar, [Blu's listing](https://cafebazaar.ir/app/com.samanpr.blu), read 21 December 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 December 2026.
