---
title: "Stalkerware app Catwatchful exposes data from 26,000 victims' phones"
date: 2025-07-02
categories: ["spyware", "flaws"]
params:
  head: "Catwatchful stalkerware exposes data of 26,000 victims"
  source: "TechCrunch"
  link: "https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/"
  source2: "Eric Daigle (the researcher)"
  link2: "https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/"
  what: "A researcher found a flaw exposing about 62,000 customer logins of this hidden Android app, which takes photos, messages, location and live audio. TechCrunch reported phone data from about 26,000 victims and called it at least the fifth spyware operation with a data spill that year."
  why: "These apps hide on the phone, and the private data they take can then leak from the seller's own servers."
  disputed: "The seller markets it as child monitoring software. The operator did not reply to TechCrunch."
---

## Background

Stalkerware is spyware that someone with physical access to a phone installs on it, often to watch a spouse or partner without their consent. TechCrunch notes that such apps are banned from the app stores and that this kind of non-consensual surveillance is illegal. Catwatchful presents itself as a child-monitoring app, but its own site promised that it is "invisible" and "cannot be detected".

## What happened

On 9 June 2025 Eric Daigle, a security researcher in Canada, opened a free trial account with Catwatchful and studied how its service worked. Victims' photos, audio recordings and other data were stored in Google's Firebase, while account information went through a separate web API of the operator's own. That API had an SQL injection flaw. Through it, Daigle could read the whole customer table: the email addresses and passwords, stored in plain text, of about 62,000 Catwatchful accounts. He wrote that this gave control of every account on the service.

He passed the finding to TechCrunch. TechCrunch saw a copy of the database from early June, which held email addresses and passwords of more than 62,000 customers and phone data from about 26,000 victims' devices, some records going back to 2018. It published its report on 2 July 2025, the same day as Daigle's write-up, and called Catwatchful at least the fifth spyware operation that year to spill its data.

TechCrunch installed the spyware on a virtual Android device with no real data and confirmed that the phone's data was uploaded to a Firebase instance used by the operation. After TechCrunch gave Google copies of the malware, Google said it had added protections to Google Play Protect, which now warns users when it detects Catwatchful or its installer. Asked about Firebase, Google said on 25 June that it was investigating; as of publication the data was still hosted there. The company hosting the API suspended the operator's account, which stopped the service briefly, but it came back on another host. Daigle reports that a filter blocking the SQL injection went up on 27 June. TechCrunch gave a copy of the database to the breach-notification service Have I Been Pwned.

## Who is affected

The app runs on Android. TechCrunch reports that most of the compromised devices were in Mexico, Colombia, India, Peru, Argentina, Ecuador and Bolivia, in that order. The spyware takes the victims' photos, messages and real-time location, and can listen through the microphone and use the front and rear cameras.

## What a person can do

TechCrunch advises making a safety plan before acting, since disabling spyware can alert the person who planted it, and points to the Coalition Against Stalkerware for help. It reports that Catwatchful, even when hidden, can be revealed by typing 543210 in the phone app's keypad and pressing call: if it is installed, the app appears on the screen. TechCrunch also links its general guide to finding and removing Android spyware. Google Play Protect now warns about Catwatchful and its installer.

## What is disputed or not known

The seller markets the app as child-monitoring software. The person TechCrunch identified as running the service opened its emails but did not reply, and TechCrunch saw no clear sign that customers would be told of the breach.

## Sources

- TechCrunch, [Data breach reveals Catwatchful 'stalkerware' is spying on thousands of phones](https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/), 2 July 2025.
- Eric Daigle, [Taking over 60k spyware user accounts with SQL injection](https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/), 2 July 2025.
