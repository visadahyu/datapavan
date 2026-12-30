---
title: "Google Messages could run an attacker's code through RCS, with no tap; Google has closed the way in"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "Google Messages RCS flaw: code could run with no tap"
  source: "Tower of Hanoi"
  link: "https://towerofhanoi.it/writeups/google-messages-rcs-rce/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html"
  what: "On 21 December the security researcher Gabriele Digregorio published an attack in which messages sent over RCS, the successor to SMS, ran code inside Google Messages on an Android phone without its owner tapping or opening anything. The app saved an incoming file under the name the sender gave it, without checking that the name stayed in the attachments folder. That let the sender plant files elsewhere in the app's private storage, which the app's own spam check later loaded. He built and tested the attack on a Pixel 9 Pro XL and reported it to Google on 2 September 2026."
  why: "Google Messages downloads RCS attachments in the background by default, so a file can arrive before the chat is opened. By the researcher's reading of later builds, Google has closed the way in and made the app reject the two kinds of file the attack relied on. The fix comes with the app, not with an Android security update, so The Hacker News says that keeping Google Messages current through the Play Store is the only way to get it."
  disputed: "Neither source reports any real attack that used this method. The researcher says the last stage does not succeed every time, and that two of the underlying flaws are still in the app, though The Hacker News notes that his attack reached them only through the opening that is now closed. Which version brought each fix is his own reconstruction; he says Google did not answer that question, nor which CVE numbers would cover the flaws."
---

## Background

RCS is a messaging standard meant to replace SMS and MMS, with group chats, read receipts and file sharing. Google Messages turns it on by itself where the phone and the network support it. The app also checks messages and numbers for spam on the phone, with small programs and models that it downloads separately from the app itself.

A zero-click attack is one that needs no tap or reply from its target.

## What happened

On 21 December 2026 Gabriele Digregorio published the details on the site of Tower of Hanoi. The attack joins several weaknesses:

1. The attacker sends files over RCS whose names contain path characters. Google Messages used the name as it came and wrote the files outside the attachments folder, in other parts of its private storage.
2. Two of the files pose as backup copies of settings that tell the app which spam-check components to load. The next time Android restarts the app, the forged settings replace the real ones.
3. An ordinary text message from a number that is not among the contacts starts the spam check, which loads the planted files.
4. A small script runs first, in an interpreter built into the app. A memory flaw in the code that processes the models then lets the attacker's own program run inside Google Messages.

The last stage depends on how memory happens to be laid out, so it can fail. The planted files survive a crash, though, and another ordinary message is enough to try again. The write-up says that removing them takes clearing the app's data.

The crafted names cannot be sent from the Google Messages app itself, which strips them. The researcher sent the files directly through Google's RCS services, using a working RCS account.

He reported the attack on 2 September 2026. Google accepted the report on 23 September and awarded a 5,000 dollar bonus for its novelty on 19 November. He says Google also told him that it removed the script interpreter because of the report.

## Who is affected

The full attack was built for and tested on one combination: a Pixel 9 Pro XL with Android 17, the security patch of 5 August 2026, and a Google Messages build from late August 2026. The researcher also found the first flaw, by reading the code, in a Google Messages build for Wear OS watches, but did not try the rest there. The attack ends inside the Google Messages process; the write-up shows no step beyond it.

## What a person can do

Keep Google Messages up to date through the Play Store. The Hacker News says phones with automatic updates turned on will already have the fixes, and that an Android security update does not bring them.

By the researcher's account, the check on file names first shipped behind a switch that Google controls from its servers, and later became permanent. For the fixed builds he gives only internal version codes: 328483063 for the permanent check, and 329290063 for the build that rejects the two kinds of file.

## What is disputed or not known

Neither source reports an attack on real people. The researcher compared 47 public builds with the help of an AI model and calls the resulting timeline a best effort; he says Google did not reply when he asked which versions held the fixes. He also says that a second file-path flaw and the memory flaw remain in the app. The Hacker News adds that the attack reached both only through the first flaw, which is fixed.

No CVE number has been assigned, according to The Hacker News. The researcher has kept his attack code private for now and intends to publish it in the coming weeks. Neither source carries a statement from Google.

## Sources

- Tower of Hanoi, [From RCS Path Traversal to Zero-Click RCE in Google Messages](https://towerofhanoi.it/writeups/google-messages-rcs-rce/), by Gabriele Digregorio, 21 December 2026.
- The Hacker News, [Researcher Chains RCS Attachment Flaw to Zero-Click Code Execution in Google Messages](https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html), 21 December 2026.
