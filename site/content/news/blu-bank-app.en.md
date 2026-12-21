---
title: "Datapavan's lab: the Blu bank app read the clipboard when opened and contacted two marketing services"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "On the project's own phone with Android 11, version 3.11.0.40 of Blu, the app of Bank Saman's digital bank, read the clipboard when it was opened; Android 11 shows no notice of this. While it was in use, it connected to WebEngage, a marketing-analytics service, and to AdTrace, an install-attribution service, beside the bank's own server. Its release build also carries development and test hosts and a crash-reporting setting that points to a development server, and its code can read device identifiers, location and contacts and checks for root, VPNs, emulators and accessibility services. These last points were read in its code, not seen running."
  why: "Anything copied before opening the app, such as a password or a one-time code, can be read by it, and Android 11 and older do not say so. Clearing the clipboard before opening it and keeping location and contacts refused limit what it can get; resetting the advertising ID limits what ad and marketing services can link across apps."
  disputed: "The bank was not asked, as Datapavan's published rule for an app's own behaviour says. The test covers one version on one phone on 12 November 2026; the current version, 3.12.0.43, was not tested."
---
