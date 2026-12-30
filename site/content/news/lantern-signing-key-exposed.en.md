---
title: "Lantern VPN: its Android signing key was exposed"
date: 2026-12-23
categories: ["vpns", "flaws"]
params:
  source: "Lantern (GitHub)"
  link: "https://github.com/getlantern/lantern/pull/9435"
  source2: "Privacy Affairs"
  link2: "https://www.privacyaffairs.com/lantern-vpn-data-breach/"
  what: "The key that signs the Android app of Lantern, a VPN for getting around internet censorship, was exposed in a break-in in December, the developers' own notes on GitHub show. Neither Privacy Affairs nor The Hacker News has found a sign that anyone made a fake Lantern with it. A new Android key is so far in use only for uploads to Google Play. The APK files for direct download stay on the exposed one for now, because installed apps must first learn to accept another. Users' email addresses are said to have been copied too, but that rests on one forum user's summary of an email from Lantern, which Privacy Affairs relays without having seen the email itself."
  why: "Android accepts an update only if it is signed with the same key as the app already installed. Whoever holds the exposed key could sign a fake Lantern that a phone would take for a real update of a copy signed with that key. Until Lantern has moved to a new key, a matching signature proves little, and what counts is where the file comes from."
  disputed: "Lantern had published no public report on the incident by 29 December, The Hacker News writes. Who broke in is not known. The storage for Lantern's downloads appears to have been writable by anyone until 19 December, a developer's note says; no altered file has been identified, and the check of the files served in that time is on the developers' list."
---

## Background

Lantern's code is developed in public on GitHub, so the clean-up after the break-in can be followed there.

The maker of an Android app signs every version with a secret key. When an update arrives, the phone compares its signature with that of the installed app and refuses the update if the two do not match.

## What happened

**The break-in.** A note of 21 December says that an attacker had read a store of Lantern's secrets that month. The key for its Linux packages was in it and was replaced on 21 December.

**The Android key.** On 23 December a developer wrote that the Android release key was exposed too. Since that day Google Play accepts Lantern's uploads only with a new key. The change covers these uploads alone, The Hacker News notes. The APKs for direct download are still signed with the exposed one: the updater in the app rejects every other key, so a sudden change would cut those users off from updates. The move to a new key needs a step of its own, the note says. Privacy Affairs and The Hacker News checked the test version of 27 December, and it still had the old signature.

**The download storage.** Another note says that the online storage with Lantern's installers appears to have been writable by anyone until 19 December. Someone who was not logged in closed off that write access that day. The note does not link this to the break-in. On 28 December Privacy Affairs compared the eight current installers on Lantern's website with the copies on GitHub and found them identical. It adds that this cannot show what the storage served earlier.

**The user data.** According to the forum user's summary, the attacker got in through an employee's computer on 15 and 16 December, and Lantern noticed on 18 December. Email addresses, account IDs, subscription status, language settings and the dates of first and last use are said to have been copied. The summary does not mention passwords, payment details or browsing history among the copied data.

## Who is affected

People who have Lantern on Android; the advice below is for all of them. According to Lantern's note, the APKs for direct download, which people get from its website or GitHub and install themselves, stay on the exposed key. The Hacker News found no mention in the notes of an exposed signing key for Windows, macOS or iOS.

If the summary is right, people who gave Lantern an email address are affected as well. The free version works without an account, Privacy Affairs writes.

## What a person can do

Privacy Affairs advises the following, and The Hacker News says the same on the first two points:

- Get Lantern and its updates only from an official place: Google Play, lantern.io or Lantern's page on GitHub.
- Install no Lantern APK from a chat, an email or a file-sharing site, even if the phone accepts it as an update.
- Do not click links in emails about Lantern. By the summary, the real email contains none, and Lantern never asks for passwords or payment details by email.
- Those for whom a link to Lantern is a danger can delete its emails, the breach notice included, and empty the bin. This is reportedly Lantern's own advice. It helps if someone searches the mailbox or the phone, but takes nobody off a copied list.

A check that compares signatures, Datapavan's among them, cannot tell a fake signed with this key from the real app by the key alone.

## What is disputed or not known

What was taken from the user database is known only from the forum user's summary, which gives no number of users. Privacy Affairs says that there is no evidence that a government has the list.

Whether Lantern has checked the older download files is not known. Privacy Affairs knows of no altered copy. To people at high risk who installed Lantern from its website before 19 December, it suggests using another tool until Lantern says whether it has checked them.

## Sources

- Lantern, [android: sign the Play bundle with the new upload key](https://github.com/getlantern/lantern/pull/9435), 23 December 2026.
- Privacy Affairs, [Lantern VPN Breach: App Signing Key Exposed, Users Told Emails Were Taken](https://www.privacyaffairs.com/lantern-vpn-data-breach/), 28 December 2026.
- The Hacker News, [Lantern VPN Breach Exposed Android and Linux Signing Keys, Direct APK Downloads Still Use One](https://thehackernews.com/2026/12/lantern-vpn-breach-exposed-android-and.html), 29 December 2026.
- Lantern, [ci: publish releases to S3 via a GitHub OIDC role](https://github.com/getlantern/lantern/pull/9430), 21 December 2026.
- Lantern, [feat: ship the apt keyring with the old and new repo signing keys](https://github.com/getlantern/lantern-server-manager/pull/37) and [feat: trust only the new repo signing key](https://github.com/getlantern/lantern-server-manager/pull/38), 21 December 2026.
- Android Developers, [Sign your app](https://developer.android.com/studio/publish/app-signing), read on 30 December 2026.
