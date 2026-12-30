---
title: "Citizen Lab finds Paragon spyware on the iPhone of Thailand's opposition leader"
date: 2026-12-10
categories: ["spyware"]
params:
  head: "Paragon spyware on Thai opposition leader's iPhone"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/thai-opposition-leader-hacked-with-paragon-spyware-during-2026-elections/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/thai-opposition-leaders-iphone-hacked.html"
  what: "Citizen Lab found, with high confidence, Paragon's spyware on the iPhone of Natthaphong Ruengpanyawut, leader of Thailand's opposition People's Party, which it analysed at his request. The phone was infected around 4 and 9 February 2026, around the election, and exploited again in March, May and June through changes the first infection had made to the operating system. The spyware could upload call history and Signal and WhatsApp chats."
  why: "Citizen Lab says changes Apple has made since then mitigate the ways in, but the spyware already on the phone was set to survive restarts and iOS updates."
  disputed: "Citizen Lab does not name the Paragon customer and calls its analysis ongoing. Paragon did not answer Reuters' requests for comment. In November, after the opposition leader posted an Apple threat notification, a government spokesman rejected his party's suggestion that the state was behind it."
---

## Background

Paragon is a spyware vendor founded in Israel and owned by a US private equity firm since 2024, The Hacker News notes. Citizen Lab, at the University of Toronto, first confirmed Paragon infections in 2025, in cases in Italy, where it identified the traces it uses here. In March 2025 it listed Australia, Canada, Cyprus, Denmark, Israel and Singapore as suspected Paragon customers; Thailand was not on that list. In 2022 Citizen Lab had found that at least 30 Thai activists, academics, lawyers and NGO workers were hacked with NSO Group's Pegasus between 2020 and 2021.

## What happened

On 3 November 2026 Natthaphong Ruengpanyawut, leader of Thailand's opposition People's Party, posted screenshots of an Apple notification saying he was being targeted by a mercenary spyware attack. Citizen Lab analysed his iPhone at his request and published its findings, with his consent, on 10 December 2026, in collaboration with the Thai groups iLaw and Digital Reach.

Citizen Lab attributes the compromise to Paragon's spyware with high confidence, based on two indicators it first found in the Italian cases: a pattern of activity it calls PRETZELBATH and a set of lasting changes to iOS it calls PRETZELBASKET. It found infections on or around 4 February 2026, two days before his party's final rally before the election, and 9 February, a day after the election. It found three further exploitations, on or around 13 March, 19 May and 26 June 2026, each close to a political event; these relied on changes the February infections had made to files of the phone's operating system. Citizen Lab assesses that the operator may have had unbroken access from February until evidence was collected, beginning in November 2026, and possibly after.

The spyware can use functions of iOS to keep watching the phone, including uploading call history and chat messages from apps such as Signal and WhatsApp. Some of its functions, including taking messages, were set to survive restarts and iOS updates. A Thai phone number that Citizen Lab associates with the attacker was found on the device and linked to the February infections.

## Who is affected

The report concerns one iPhone, that of the leader of Thailand's main opposition party. The Hacker News reports that a former prime minister, Abhisit Vejjajiva, said he had received a similar Apple warning; which spyware was involved in his case is not known.

## What a person can do

Citizen Lab assesses that the February access came through an Apple service, which it does not name, and that changes Apple has made since then mitigate those ways in. The Hacker News concludes that keeping iOS up to date is the defence the findings support, while noting that the spyware on this phone was set to survive updates once installed.

## What is disputed or not known

Citizen Lab does not attribute the infection to a particular Paragon customer and says its investigation is ongoing. The purpose of the three later exploitations is not established; they may have served to update the implant, clean up traces or load new capabilities. In November, the People's Party suggested that the state could be behind the targeting, which a government spokesman rejected. The Hacker News, citing Reuters, reports that the government did not immediately respond to the new findings and that Paragon did not return Reuters' requests for comment. Apple did not address the Thai cases directly, saying its notifications are meant to inform people at risk without tipping off the attackers.

## Sources

- Citizen Lab, [Thai Opposition Leader Hacked With Paragon Spyware During 2026 Elections](https://citizenlab.ca/research/thai-opposition-leader-hacked-with-paragon-spyware-during-2026-elections/) (Citizen Lab Brief), 10 December 2026.
- The Hacker News, [Thai Opposition Leader's iPhone Hacked With Spyware Built to Survive Reboots and iOS Updates](https://thehackernews.com/2026/12/thai-opposition-leaders-iphone-hacked.html), 11 December 2026.
