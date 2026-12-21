---
title: "Hack of Gravy Analytics shows how location data from apps reaches brokers"
date: 2025-01-07
categories: ["data"]
params:
  source: "404 Media"
  link: "https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/"
  source2: "The Register"
  link2: "https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/"
  what: "Hackers claimed to have stolen customer lists and smartphone location data from the broker Gravy Analytics, which later confirmed a breach. A lawsuit says the coordinates came through apps including Tinder, Grindr and Candy Crush."
  why: "Location data from everyday apps can end up with companies the user has never heard of, and then with hackers."
  disputed: "Gravy says it does not track users itself and licenses the data from brokers and aggregators. The 17 TB size is the hacker's claim, and the app list comes from a lawsuit."
---

## Background

Gravy Analytics is a US location data broker; its subsidiary Venntel has sold smartphone location data to the US government, 404 Media reports. In 2023 it merged with Unacast, a company founded in Norway. TechCrunch reports that Gravy claims to track more than a billion devices a day and gets much of its data from real-time bidding, the split-second auctions that decide which ad a phone shows, in which bidders can see details about the device, its IP address and sometimes its precise location.

## What happened

On 7 January 2025 404 Media reported that hackers claimed to have broken into Gravy Analytics and stolen customer lists, information about the wider industry and location data from smartphones showing people's precise movements, and that they threatened to publish it. The Register reports that a criminal posted screenshots on XSS, a Russian-language cybercrime forum, claiming that 17 TB of records had been taken from the company's Amazon cloud storage.

In a notice to Norway's data protection authority, filed by its lawyers, Gravy Analytics said that on 4 January 2025 it identified unauthorised access to its Amazon cloud environment, apparently through a misappropriated access key, and that it learned of it from the intruder. It said the intruder obtained some files whose contents, and whether they held personal data, were still under investigation; that any personal data was likely tied to users of third-party services that supply data to Gravy; and that it changed its access keys and briefly took its data processing platform offline. It also informed the UK's Information Commissioner's Office.

TechCrunch reported that the hacker published a sample of more than 30 million location points, according to Baptiste Robert of Predicta Lab, who obtained it. It included devices at the White House, the Kremlin, Vatican City and military bases, and could follow an ordinary person from New York to their home in Tennessee. The Register reported on 6 February 2025 that a new lawsuit in northern California, at least the fourth against Gravy since January, alleges that the stolen data held tens of millions of phone coordinates in the US, Russia and Europe, obtained through apps such as Tinder, Grindr, Candy Crush, Subway Surfers, Moovit, MyFitnessPal and many VPN apps.

## Who is affected

People whose phone apps showed ads or shared location in the advertising system, on Android and iPhone, in many countries. TechCrunch notes that apps named in the sample, including FlightRadar, Grindr and Tinder, denied any direct business link with Gravy but acknowledged showing ads; by the way the ad system works, an app's users can have their data collected without the app knowing or agreeing.

## What a person can do

TechCrunch, citing the Electronic Frontier Foundation, suggests an ad blocker or a content blocker on the phone. On Android, it advises going to Privacy, then Ads, in the phone's settings and deleting the advertising ID if the option exists, or otherwise resetting it regularly; on an iPhone, switching off apps' requests to track. It adds that refusing apps precise location when they do not need it reduces how much data exists.

## What is disputed or not known

Gravy says it does not track phone users or collect location data directly from people or apps, but licenses commercially available data that brokers and aggregators buy at scale. The 17 TB size is the hacker's claim; the company's own notice did not confirm the contents of the files. The list of apps comes from a lawsuit's allegations, not from a court's finding. 404 Media found that much of the location data was inferred from IP addresses rather than taken from a phone's GPS. Gravy-Unacast did not respond to The Register.

## Sources

- 404 Media, [Hackers Claim Massive Breach of Location Data Giant, Threaten to Leak Data](https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/), 7 January 2025 (only its opening is free to read).
- The Register, [Coordinates of millions of smartphones feared stolen, sparking yet another lawsuit against data broker](https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/), 6 February 2025.
- Gravy Analytics / Unacast, [Notification of a personal data breach to the Norwegian Data Protection Authority](https://s3.documentcloud.org/documents/25485205/datatilsynet-unacast-security-incident-notification-redacted.pdf) (redacted copy on DocumentCloud), January 2025.
- TechCrunch, [A breach of Gravy Analytics' huge trove of location data threatens the privacy of millions](https://techcrunch.com/2025/01/13/gravy-analytics-data-broker-breach-trove-of-location-data-threatens-privacy-millions/), 13 January 2025.
