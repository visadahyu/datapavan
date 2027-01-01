---
title: "Apple and Google will tell apps a person's age range, in some places with no way to refuse"
date: 2026-12-23
categories: ["law", "data"]
params:
  head: "Apple and Google tell apps your age range, in places by law"
  source: "Apple"
  link: "https://developer.apple.com/support/age-assurance/"
  source2: "Android Developers (Google)"
  link2: "https://developer.android.com/distribute/age-appropriate-experiences/regional-protections"
  what: "From January 2027 more phone users will have their age range passed on to any app that asks for it, without being able to refuse. Apple says that for Apple Accounts created in California from 1 January it shares the range automatically. Google says that Google Play does so on a mandatory basis for users in California and Brazil from January. In Texas, by their pages, both companies share it already. In most other places it is the person, or a child's parent, who decides. By both companies' pages an app gets a range, such as 13 to 15 or 18 and over, and not the birth date."
  why: "The rule is made for children but takes in adults too: an app learns that someone is 18 or over. It can also learn how the age was established, for example by the person's own statement or by a check. Where sharing is mandatory, Google's setting stands at \"Always share\" and cannot be changed. Apple's setting stands at \"Always\" there too, with limits on changing it. Elsewhere the setting starts at asking first, and a person can choose never to share."
  disputed: "Apple's pages do not agree with each other. For California, the one for developers names accounts created from 1 January, the one for users accounts created from 29 December. For Brazil, one says that the person or parent agrees to sharing, the other that it cannot be turned off. The Electronic Frontier Foundation (EFF) says that California's law leads to censorship and puts more personal data at risk. Google says that it has concerns about privacy and trust with some parts of the US state laws."
---

## Background

Several laws now want apps to know whether a user is a child. Apple and Google answer them with a tool each, Declared Age Range and Play Age Signals. An app asks the tool, and the phone's system or the app store replies with a range.

An analysis by a committee of California's Assembly, of April 2026, describes that state's law as it stood then. When an account is set up, an adult gives the age or birth date of the child who uses the device. Apps must ask for the range when they are downloaded and launched. They may pass it on only as the law requires.

## What happened

On 23 December Apple updated its page for developers. In California, a parent or guardian must confirm the age of anyone under 18 who opens a new Apple Account from 1 January 2027. In Alabama Apple has paused its plans, because the state has not finished its rules; Google expects to start there in mid-2027.

**What an app learns from Google Play:**

- One of four ranges: 0 to 12, 13 to 15, 16 to 17, or 18 and over. An app can set up to three age limits of its own instead.
- A code for the source of the age: stated by the person, managed by a parent, or checked, for example with a credit card, a selfie or an ID. The codes for checks are given only where a check is mandatory.

Google's terms allow apps to use the answer only for age-appropriate content, not for advertising or profiling.

**What an app learns from Apple:** the range and a signal about how it was established. For someone under age it may also learn whether certain parental controls are on.

**Whether the person is told.** Where sharing is mandatory in US states, Google shows no question in the app. Apple says that users in Texas are notified when their range is shared; its entry for California does not mention a notice.

## Who is affected

- **Texas:** by Apple's page for developers, accounts created since 4 June 2026; on Google Play, users whom Google counts as eligible.
- **California:** accounts created from 1 January 2027 by Apple's page for developers, or from 29 December 2026 by its page for users (with version 27.3 or later); users of Google Play from January.
- **Brazil:** users of Google Play from January. For Apple, see above.
- **Everywhere else:** an app can ask, and the person or parent can say no. Apple says new age rules for its accounts will soon apply in Indonesia and the United Arab Emirates, and lists Utah and Louisiana as "coming soon".

## What a person can do

- **Android:** in the Google Play Store, tap the profile picture, then Settings, Age sharing and family, Age range sharing. The choices are "Always share", "Ask before sharing", which is the default, and "Never share". The same page lists the apps that have asked.
- **iPhone:** in Settings, tap your name, then Personal Information, Age Range for Apps. It shows which apps asked for the range and which received it. For a child in a Family Sharing group a parent sets this under Settings, Family.
- **California, Apple:** an adult with a new account who does not want to prove their age can go on using the device, but cannot download apps rated 18+, Apple says.

## What is disputed or not known

PPC Land, a trade publication on advertising, points out that Apple's page of 23 December does not say how it will treat California accounts that existed before. Apple's page for users, of 29 December, does not settle it: it names only new accounts, but begins its line on sharing with "For all accounts". None of the sources says how many apps ask for the range.

The EFF, a digital rights group, argues that apps may shut out young people to avoid liability, and that age information will be in more companies' hands. The Assembly's analysis says that the law keeps apps from ignoring that children use them.

## Sources

- Apple, [Age assurance frameworks and updates](https://developer.apple.com/support/age-assurance/), 23 December 2026.
- Google, [Regional age-related protections on Play](https://developer.android.com/distribute/age-appropriate-experiences/regional-protections), 15 December 2026.
- Google, [Understand age signals responses](https://developer.android.com/google/play/age-signals/understand-age-signals-responses), [Request age signals](https://developer.android.com/google/play/age-signals/request-age-signals) and [Play Age Signals overview](https://developer.android.com/google/play/age-signals/overview), read on 1 January 2027.
- Google, [About age range sharing on Google Play](https://support.google.com/googleplay/answer/17232873), read on 1 January 2027.
- Google, [Changes to Google Play for upcoming app store bills for users in applicable US states](https://support.google.com/googleplay/android-developer/answer/16569691), read on 1 January 2027.
- Apple, age requirements for an Apple Account in [California](https://support.apple.com/en-us/149442), 29 December 2026, and in [Brazil](https://support.apple.com/en-us/126783), 26 October 2026.
- Apple, [Share your age range with apps](https://support.apple.com/en-us/122770), 14 September 2026, and [Age Range for Apps & Privacy](https://www.apple.com/legal/privacy/data/en/age-range-for-apps/), read on 1 January 2027.
- California State Assembly, Committee on Privacy and Consumer Protection, [analysis of AB 1856](https://apcp.assembly.ca.gov/system/files/2026-04/ab-1856-wicks-apcp-analysis.pdf), 21 April 2026.
- PPC Land, [California gets Apple's age checks on January 1. Alabama gets a pause](https://ppc.land/california-gets-apples-age-checks-on-january-1-alabama-gets-a-pause/), 27 December 2026.
- Electronic Frontier Foundation, [A.B. 1043's Internet Age Gates Hurt Everyone](https://www.eff.org/deeplinks/2026/03/ab-1043s-internet-age-gates-hurt-everyone), 12 March 2026.
