---
title: "European Parliament debates spyware delivered through targeted ads, after Citizen Lab's AdFection report"
date: 2026-12-17
categories: ["spyware", "data"]
params:
  head: "Spyware through targeted ads: European Parliament debate"
  source: "European Parliament"
  link: "https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today"
  source2: "Citizen Lab"
  link2: "https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/"
  what: "Citizen Lab reported in October that Discover-Tech, an Israeli ad company, ran a platform that let spyware makers pick a person by their advertising ID or IP address and infect the device the moment an ad was shown, with no tap. It linked attacks in 2024 and 2025 on at least 45 devices at Al Jazeera to Candiru's spyware delivered this way. From March to June 2026, the company's ads carrying its attack script were shown in 75,373 Android and iOS apps and on 120,768 websites. On 17 December the European Parliament debated recent revelations on digital advertising used to deliver zero-click spyware."
  why: "Most people shown these ads were not selected and got no attack code, but the ads still sent data about their device back to the company. Citizen Lab advises resetting the phone's advertising ID, turning off ad tracking and using ad blocking."
  disputed: "Discover-Tech and Candiru did not answer Citizen Lab. The ads also reached networks of NATO, the United Nations and EU institutions, but Citizen Lab says an ad shown there does not in itself confirm targeting or infection."
---

## Background

When an app or a website shows an ad, the ad is usually picked in a real-time auction. The app's ad code shares details about the user and the device, such as advertising identifiers, location and IP address, so that buyers can decide whether to bid. Citizen Lab explains that this system is designed to let buyers target a single person by their mobile advertising ID, a cookie ID or an IP address, and that an ad can carry code that runs inside the app or the browser while it is shown.

## What happened

On 15 October 2026 Citizen Lab, at the University of Toronto, published a report on Discover-Tech, an Israel-based company that presents itself as an advertising company. Citizen Lab found that the company runs a platform called Controlium that lets its customers pick a person by advertising ID, browser identifier or IP address, and then profile the device or infect it automatically when an ad is shown. Citizen Lab calls this kind of attack AdFection. It describes the report as the first public technical confirmation of a zero-click spyware attack delivered through targeted ads.

Many of the company's ads carried a script that, when the ad was shown, contacted a Discover-Tech server and sent the user's advertising identifiers. The server decided whether that device should receive code. For most viewers it returned nothing.

In 2024 and 2025, at least 45 devices at the news network Al Jazeera were targeted in attacks that Citizen Lab links with high confidence to Candiru's spyware delivered through Discover-Tech's ads. Network logs from Al Jazeera showed each infected device first contacting Discover-Tech's servers, then a Candiru checking server, then a Candiru command server. The spyware sample recovered from one device was a Windows file. Candiru has since renamed itself Integrity Labs.

Citizen Lab also analysed almost four billion bidding records that a Discover-Tech server left open to anyone. From March to June 2026, ads with the attack script were shown to users of 75,373 Android and iOS apps and to visitors of 120,768 websites. Citizen Lab found that Discover-Tech had been listed as an approved vendor by Google and by the industry group IAB Europe, and that both removed it in early October 2026; Google also cut its access to its ad exchanges.

On 17 December 2026 the European Parliament held a plenary debate, with Commission Executive Vice-President Stéphane Séjourné, on "recent revelations on the weaponisation of digital advertising for zero-click spyware". EU Perspectives reported that he said the information, if correct, would be of great concern, but that it falls to national authorities to investigate.

## Who is affected

The ads ran in Android and iOS apps of many kinds, including media players, a messenger, games, weather and email apps, and on news and other websites in many countries. Citizen Lab says iOS apps showed fewer of these ads than Android apps. Its data show ads displayed on the networks of NATO, the United Nations, the European Parliament, the European Commission and the Council of the EU's General Secretariat, and of ministries, armed forces and infrastructure operators in several countries.

## What a person can do

Citizen Lab lists steps that reduce some of this risk: regularly reset the phone's advertising ID, turn off ad tracking and use apps' opt-out features; use a trusted ad-blocking extension in the browser and consider a browser that blocks tracking; and consider ad blocking for the whole network, such as on a home router. It recommends expert help for anyone at higher risk because of who they are or what they do.

## What is disputed or not known

Discover-Tech, Candiru (Integrity Labs) and several other companies named in the report did not answer Citizen Lab's requests for comment within the time given. Citizen Lab says an ad shown on a sensitive network does not by itself confirm targeting or infection, and that its view covers only one of the company's ad platforms over a limited period. How many people were actually infected is not known.

## Sources

- European Parliament, [EP Today](https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today), 17 December 2026.
- Citizen Lab, [Exposing AdFection: How Discover-Tech Turned Targeted Ads Into a Pipeline for Zero-Click Mercenary Spyware](https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/) (Report 195), 15 October 2026.
- EU Perspectives, [Spyware adverts put Israel's EU data privileges under fire](https://euperspectives.eu/2026/12/european-lawmakers-demand-action-as-online-ads-becomes-a-weapon-for-spyware/), 18 December 2026.
