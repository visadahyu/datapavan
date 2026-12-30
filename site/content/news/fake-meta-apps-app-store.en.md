---
title: "Fake Meta Muse and Ads Manager iPhone apps targeted Facebook accounts"
date: 2026-12-17
categories: ["malware", "data"]
params:
  head: "Fake Meta Muse and Ads Manager apps on Apple's App Store"
  source: "Hussein Saleh"
  link: "https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/"
  source2: "Fox News"
  link2: "https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts"
  what: "Apps on Apple's App Store that posed as Meta's Muse assistant or Ads Manager were built to take over Facebook accounts, the independent researcher Hussein Saleh reported on 1 and 17 December. He found that they passed Apple's review as harmless tools and that a server then switched on a Facebook login inside them. The login page was Facebook's real one, opened in the app's own browser window, where the app can read the signed-in session. Several bought ads that put them above Meta's own apps in the store's search. Apple confirmed that it removed the 19 apps of November and that nine of them could change how they worked after approval."
  why: "Two-factor authentication does not help here: the person signs in to the real Facebook, and the session is taken afterwards. For the same reason, Saleh says, changing the password alone may not be enough; the other sessions have to be signed out too. An app that Apple removes from the store can still be on a phone. The case also shows that a place in the official store, even at the top of its search, does not prove that an app comes from the company it names."
  disputed: "Saleh inspected three of the 19 November apps; he counts the others because they match the pattern. In one Muse app the login had been delivered but was still switched off when he captured it, and he could not open the encrypted field that he believes holds the destination of the session. That this app sends the session away is his inference from the earlier apps. No answer from Apple about the Muse apps was found, and how many accounts were taken is not known."
---

## Background

Apple reviews apps before they reach the App Store. Saleh says he first reported this method to Apple on 19 July 2025. The apps of that time opened as a notepad, a map or a wallet and later showed a Facebook login. He signed in to one with a test account from Meta. Within two to four hours the account had lost its ad account and business portfolio, and posts he had not written appeared on it. By his account, Apple removed the apps but closed his report as out of scope for its product security team.

Meta launched Muse, its personal AI agent, on 8 September 2026. That gave such apps a new name to copy.

## What happened

**In November,** 19 apps that looked like Meta Ads Manager or Meta Business Suite were approved between 18 and 30 November, each under a different developer account. On 30 November and 1 December, two of them in turn held the paid place above Meta's own apps in a search for "ads manager". In one test, an app worked as a business tool in airplane mode and turned into "Meta Ads Manager" seconds after going online, with no update. In the three apps he inspected, Saleh found the names of Facebook's session cookies, the small files that keep a person signed in, and functions for reading cookies and uploading data. He published his report on 1 December, and all 19 were gone by 2 December.

**In December,** new apps copied the logo of Muse or of Business Suite. Saleh's capture of one, Muse Agent - Advertisers, shows a server handing it a complete Facebook login screen on each launch, with a switch set to off. He filmed another, Agen AI – Profit Tracker, turning into "Meta Agen AI" with a Facebook login, without an update. The server's own pages, he writes, describe a service that other people can sign up for and use with their own apps. His tracker lists the apps he ties to this server as removed by 19 December.

## Who is affected

People who installed one of these apps on an iPhone or iPad and signed in to Facebook in it. With the session, Saleh says, an attacker reaches whatever the account controls: Pages, ad accounts and their budgets, and linked Instagram and WhatsApp accounts.

As read on 25 December 2026, his tracker counts 39 fake Meta apps since July 2025, 38 of them removed. A few of these only used the Muse name and charged money; he found no Facebook login in them.

## What a person can do

- Before signing in, check the developer's name in the store. Meta's own apps are published by Meta Platforms, Inc.
- Do not rely on the first search result if it is marked "Ad".
- Compare the apps on the phone with the names in the tracker or in Fox News's list. On an iPhone they are under Settings, General, iPhone Storage.
- Anyone who signed in through such an app should delete it, change the Facebook password from a trusted device and sign out of all other sessions, in Accounts Center or the Meta Account settings, under "Password and security", "Where you're logged in". Saleh warns that the stolen session can look like one's own login there.
- People who manage a business account should also look for unknown administrators and partners, and check payment methods and recent spending.
- Keep two-factor authentication on, Fox News advises: it still protects against many other attacks.

## What is disputed or not known

Apple told Fox News that nine of the 19 had features that changed them after approval; it did not say this of all 19. It also said that the developers had been removed from its program or were being removed. A Meta spokesperson called the people behind the apps "highly adversarial" and advised downloading Ads Manager only from Meta's official listing.

The Hacker News lists five Muse apps as taking Facebook accounts. Saleh's tracker says that one of the five, Muse Ai Prompt Helper: Agent, charged people for its use and did not take sessions.

Who is behind the apps is not known. Saleh stresses that the sellers' names in the store may be bought, invented or stolen identities, so none is given here.

## Sources

- Hussein Saleh, [Fake Meta Muse AI Apps Are Stealing Facebook Accounts on the App Store](https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/), 17 December 2026.
- Fox News, [Apple removes 19 fake apps targeting Facebook accounts](https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts), 14 December 2026.
- Hussein Saleh, [19 Fake Meta Ads Manager Apps Passed App Store Review in 12 Days. Apple Sold Two of Them Its Top Ad Slot](https://husseinsaleh.com/2026/12/01/fake-meta-ads-manager-apps-pass-app-store-review-apple-ads/), 1 December 2026, updated 2 December 2026.
- Hussein Saleh, [The Fake Meta Apps Apple Keeps Approving](https://husseinsaleh.com/fake-meta-apps-tracker/), as read on 25 December 2026.
- The Hacker News, [Five Fake Meta Muse Apps on Apple's App Store Hijack Facebook Accounts Despite 2FA](https://thehackernews.com/2026/12/five-fake-meta-muse-apps-on-apples-app.html), 19 December 2026.
