---
title: "WhatsApp warns about 90 people of Paragon spyware; traces found on Android phones"
date: 2025-01-31
categories: ["spyware"]
params:
  head: "WhatsApp warns some 90 people of Paragon spyware"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html"
  what: "WhatsApp notified about 90 accounts it believed were targeted with Paragon's Graphite, including journalists and civil society members, after stopping an attack that needed no tap. Citizen Lab later reported signs of infection on Android phones in Italy."
  why: "Citizen Lab notes Android's logs are sporadic, so finding no trace does not prove a phone was never infected."
  disputed: "Paragon's chairman said Citizen Lab's summary had several inaccuracies, without naming them. Italy's government first denied knowledge, then confirmed it was a Paragon customer and that its intelligence service had used Graphite, and denied targeting journalists."
---

## Background

Paragon Solutions was founded in Israel in 2019 and sells spyware called Graphite to governments. It presents itself as different from vendors such as NSO Group, with safeguards against abuse; a senior executive said in 2021 that it would sell only to governments that respect fundamental rights, Citizen Lab notes. In December 2024 it was bought by the US investment group AE Industrial Partners, The Hacker News reports.

## What happened

Citizen Lab mapped server infrastructure that it attributes to Graphite and shared the details with Meta, which said they were pivotal to its investigation. WhatsApp then found and stopped a Paragon exploit that needed no action from the target. The Hacker News reports that WhatsApp neutralised the attack in December 2024 and that it was suspected to involve a crafted PDF file sent to people added to WhatsApp groups. On 31 January 2025 WhatsApp notified about 90 accounts it believed were targeted, including journalists and members of civil society, in more than two dozen countries, and sent Paragon a cease-and-desist letter.

On 19 March 2025 Citizen Lab published "Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations". It analysed the Android phones of three people in Italy who had received WhatsApp's notification: a journalist and two people from an organisation that rescues migrants at sea. Using an Android forensic trace it calls BIGPRETZEL, which WhatsApp confirmed it believes is associated with Paragon, Citizen Lab found signs of infection on two of the three phones. On one, the spyware was running on several dates between 22 December 2024 and 31 January 2025, and had also infected two other apps, including a popular messaging app. The report also identifies suspected Graphite deployments in Australia, Canada, Cyprus, Denmark, Israel and Singapore, and possible links to the Ontario Provincial Police in Canada.

## Who is affected

WhatsApp users whom WhatsApp notified, in many countries; the Italian government said that seven Italian citizens were among them, and that the phone numbers targeted were tied to several European countries. Citizen Lab's forensic findings concern Android phones in Italy. It also analysed the iPhone of a person working closely with the Italian targets, who had received an Apple threat notification, and found an attempt in June 2024 to infect it with novel spyware, which Apple said it had patched in iOS 18; whether that attempt was Paragon's is not established.

## What a person can do

WhatsApp told the affected users and gave them information on how to protect themselves, The Hacker News reports. Citizen Lab offered notified people in civil society optional forensic analysis. Citizen Lab warns that Android's logs are sporadic: finding no BIGPRETZEL trace on a phone does not show that it was not hacked, since the relevant logs may not have been captured or may have been overwritten.

## What is disputed or not known

Paragon's executive chairman told Citizen Lab that the summary of its report contained "several inaccuracies", but did not say which, even when asked. Italy's government first denied knowledge, on 6 February 2025. On 12 February a minister confirmed that the government was a Paragon customer, and the director of the external intelligence service AISE told a parliamentary committee that his agency had used Graphite, while denying that it had spied on journalists and activists. The government later said it had suspended the use jointly with Paragon pending an investigation. Who carried out the attacks on the people notified, and how long the campaign ran, are not known.

## Sources

- Citizen Lab, [Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations](https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/), 19 March 2025.
- The Hacker News, [Meta Confirms Zero-Click WhatsApp Spyware Attack Targeting 90 Journalists, Activists](https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html), 1 February 2025, updated.
