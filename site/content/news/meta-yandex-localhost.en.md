---
title: "Facebook, Instagram and Yandex apps tied web browsing to users via a local channel"
date: 2025-06-03
categories: ["data"]
params:
  head: "Meta and Yandex apps tied web browsing to Android users"
  source: "Local Mess researchers (IMDEA Networks, KU Leuven, Radboud University)"
  link: "https://localmess.github.io/"
  source2: "Privacy International"
  link2: "https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model"
  what: "Researchers found Meta and Yandex scripts on websites passing identifiers to the companies' Android apps through the phone's own local ports, tying web visits to the user, even in Incognito mode. Both stopped after the disclosure in June 2025, the researchers say."
  why: "No Android permission was needed, so nothing on the phone's permission screens showed this link."
  disputed: "Meta said it was in discussions with Google about a possible miscommunication over how Google's policies apply; it gave no other explanation. No public answer from Yandex was found in the sources read."
---

## Background

Websites often embed tracking scripts from large companies, such as Meta Pixel and Yandex Metrica, to measure visits and ads. On their own, these scripts see a browser, not a known person: Meta's _fbp cookie, for example, is different on every site. Android lets any app with internet access listen on "localhost", the phone's internal network address, and browsers on the same phone can reach it without asking the user.

## What happened

On 3 June 2025 researchers from IMDEA Networks, KU Leuven and Radboud University published "Local Mess". They found that Meta's Facebook and Instagram apps and several Yandex apps, including Maps, Navigator, Browser and Search, listened silently on fixed local ports. When the user then visited a website with Meta Pixel or Yandex Metrica in a mobile browser, the script passed identifiers to the app through those ports.

In Meta's case, the Pixel sent the _fbp cookie to the Facebook or Instagram app, which sent it to Meta with the user's persistent identifiers, linking the web visit to a logged-in account. In Yandex's case, the app returned the phone's Android advertising ID and other identifiers to the script, which sent them to Yandex's servers. The researchers date Yandex's use of this method to 2017 and Meta's to September 2024.

Their crawl of the top 100,000 websites found Meta Pixel sending to localhost on about 15,700 sites visited from Europe and 17,200 from the United States, and Yandex Metrica on about 1,300. On most of those sites this happened even without accepting cookies. The researchers also showed that, because Yandex's method used plain web requests, any other app listening on the same ports could read which sites the user visited; they found no other app doing so.

On the day of publication, the researchers wrote that Meta's Pixel script had stopped sending to localhost and its code had been almost completely removed, and that Yandex had also stopped. Their peer-reviewed paper was accepted at the 35th USENIX Security Symposium, in 2026.

## Who is affected

Android users who had the Facebook, Instagram or listed Yandex apps installed and visited websites carrying these scripts. The researchers say the method worked even when the user was not logged in on the browser, used Incognito mode or cleared cookies. In their tests, Chrome and Edge were affected by both methods, Firefox by Yandex's, DuckDuckGo minimally, and Brave by neither. They found no evidence of this on iOS, though they say it is technically possible there.

## What a person can do

The researchers say Android's permission controls, Incognito mode, resetting the advertising ID and clearing cookies do not stop this method. Fixes came from browser makers after the researchers' disclosure: Chrome 137, released on 26 May 2025, blocks the ports and the technique Meta used, at first for a subset of users; Firefox 139 blocks the ports; DuckDuckGo amended its blocklist; Brave already asked for consent before localhost access. Using an updated browser with these protections is the step the sources describe.

## What is disputed or not known

Meta engaged in discussions with Google "to address a potential miscommunication regarding the application of their policies", Privacy International reports, and removed the code on the day the research was published without offering an explanation. No public answer from Yandex was found in the sources read. Meta and Yandex published no documentation of the method, the researchers say, and Meta gave no explanation to developers who asked about it in its forums in 2024. Why Meta stopped on the day of publication is not known.

## Sources

- Local Mess researchers (IMDEA Networks, KU Leuven, Radboud University), [Disclosure: Covert Web-to-App Tracking via Localhost on Android](https://localmess.github.io/), 3 June 2025, with later updates.
- Privacy International, [Meta and Yandex break security to save their business model](https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model), 16 July 2025.
