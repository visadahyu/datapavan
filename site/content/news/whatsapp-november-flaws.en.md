---
title: "WhatsApp fixes three flaws; one in the Android app may have been used with scam messages"
date: 2026-11-20
categories: ["flaws"]
params:
  head: "WhatsApp fixes three flaws, one perhaps used in scams"
  source: "WhatsApp"
  link: "https://www.whatsapp.com/security/advisories/2026"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html"
  what: "WhatsApp's November advisory lists three flaws. In WhatsApp and WhatsApp Business for Android before 2.26.17.4, a crafted ad-reply message shown in a chat could make the phone load media from an attacker's server and so reveal its IP address. Another Android flaw, fixed in 2.26.35.74, let a crafted message from an unofficial client delete local WhatsApp files once tapped. The third concerned how the apps check Meta AI's servers."
  why: "WhatsApp describes the first flaw as working when the message is shown in a chat, and names no tap. The US agency CISA added it to its list of exploited flaws on 9 December, and WhatsApp advises keeping the app up to date."
  disputed: "WhatsApp's own wording is hedged: the flaw may have been abused with spam messages. A spokesperson said it believes a scammer used it to make scam messages seem more credible, without saying how many people were targeted or with what success. WhatsApp says it saw no evidence that the other two flaws were exploited."
---

## Background

WhatsApp publishes security advisories that list fixed flaws by CVE number, with the app versions affected. "Click to WhatsApp" ads let businesses start a chat with a person from an ad; replies to such ads appear in a chat thread. An IP address can reveal a person's approximate location and network.

## What happened

WhatsApp's advisories page for 2026 lists three flaws under a "November Update"; the page gives no day, and The Hacker News reported them on 20 November 2026.

- **CVE-2026-23871.** In WhatsApp for Android and WhatsApp Business for Android before 2.26.17.4, ad-reply links were not fully checked. If an attacker sent media from a server they controlled when a crafted Click to WhatsApp ad-reply message was rendered and displayed in a chat, the target's phone could reveal its IP address to the attacker. WhatsApp's own security team found it. The Hacker News gives it a CVSS score of 3.5.
- **CVE-2026-102769.** In WhatsApp for Android before 2.26.35.74, tapping a specially crafted "order details" message sent from an unofficial client could trigger an SQL injection that deleted WhatsApp files stored on the phone. If the user was online when the message arrived, it could also leak one bit of information about the chat database through a timing side channel. An outside researcher reported it through Meta's bug bounty.
- **CVE-2026-44908.** The apps did not properly check the certificate chain in the verifier for Meta AI's confidential computing servers, so someone inside Meta's infrastructure could have bypassed the hardware root of trust. It affected WhatsApp for iOS before 2.26.24.72, WhatsApp Business for iOS and WhatsApp for Mac before 2.26.23.72, WhatsApp for Android before 2.26.23.74 and WhatsApp Business for Android before 2.26.23.70. Meta's internal researchers found it.

On 9 December 2026 the US Cybersecurity and Infrastructure Security Agency (CISA) added CVE-2026-23871 to its catalogue of known exploited vulnerabilities, giving US federal civilian agencies until 23 December to apply the fix.

## Who is affected

Users of WhatsApp and WhatsApp Business on Android older than the fixed versions named above, for the first two flaws; and users of WhatsApp on iOS, Mac and Android older than the listed versions, for the third.

## What a person can do

WhatsApp advises users to keep their apps and devices up to date. On Android, the ad-reply flaw is fixed from version 2.26.17.4 and the "order details" flaw from 2.26.35.74. WhatsApp's description of the ad-reply flaw says it worked when the message was rendered and displayed in a chat, and names no tap.

## What is disputed or not known

WhatsApp's wording on the ad-reply flaw is hedged: it "may have been abused in conjunction with specific spam messages". A spokesperson told The Hacker News that the flaw was found while disrupting a scam campaign and that "we believe a scammer was using it to make their scam message seem more credible". WhatsApp did not say how large the activity was or whether it succeeded. For the "order details" flaw, WhatsApp says it has seen no evidence of exploitation in the wild. For the Meta AI flaw, it says any forged certificate would first have had to be published to a third-party transparency ledger, and that the ledger confirms no exploitation.

## Sources

- WhatsApp, [WhatsApp Security Advisories 2026](https://www.whatsapp.com/security/advisories/2026), November Update.
- The Hacker News, [WhatsApp Patches 3 Security Flaws, Including Android Bug Suspected of Use in Scams](https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html), 20 November 2026, updated after 9 December 2026.
