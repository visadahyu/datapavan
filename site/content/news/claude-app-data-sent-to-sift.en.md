---
title: "Claude sent chat titles, and some phones' location, to a fraud-detection company, Anthropic says"
date: 2027-01-01
categories: ["data"]
params:
  head: "Claude: chat titles and some phones' location went to Sift"
  source: "Anthropic"
  link: "https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html"
  what: "Anthropic, the maker of the AI assistant Claude, says that it unintentionally sent the titles of chats, projects and artifacts to Sift, a company it uses to detect fake accounts and fraud. In what it calls limited cases Sift may also have collected a phone's location, where a person had given the Claude mobile app access to it. The titles went out from the web and desktop versions, at different times between June 2024 and December 2026. Anthropic says that full conversations were not shared and that Sift is working with it to delete the data. Days earlier it had ended a hidden device check in its desktop app, and had said that its phone apps held code for a similar one."
  why: "A chat title is usually a short summary of the chat, and it can repeat what the person typed word for word. On phones it is the location that matters: access given to one app can also serve another company whose code is built into it. Anthropic says that app versions released between September 2025 and July 2026 are concerned, and tells people on iOS and Android to have version 1.260709 or later."
  disputed: "That it was unintentional, that no full conversations were sent and that the data is being deleted is Anthropic's own word. It does not say how many people are concerned or how exact the location was. On the device check, critics accuse the company of playing down what its code could do. The security researcher Patrick Wardle, who examined the Mac version, would not call the check spyware \"in the traditional sense\", going by what he could verify on macOS, and finds Anthropic's explanation plausible."
---

## Background

Anthropic says it has seen a rise in fake accounts that are opened in bulk and resold, also to people it has banned. It uses Sift, an outside company, to detect such accounts. Artifacts are documents and small apps that Claude makes in a chat.

## What happened

On 27 December a developer who uses the name WildVariable01 wrote about a hidden module in Claude Desktop that examined the computer. Anthropic confirmed the check and ended it. People then looked further and found Sift's code in the desktop and web versions. Later Anthropic published a page on what it had sent to Sift.

**On phones:**

- Location. If a person had given the Claude app access to it, Sift may have collected the device's location.
- Device check. Anthropic says its iOS and Android apps held code "related to a similar test". It is switched off, the data collected is being deleted, and coming updates will remove the code.

**On the web and the desktop:**

- Titles of chats, projects and artifacts.
- Page addresses. If someone opened Claude from a link with a question already filled in, the address may have included that question.
- Device check. It ran in the desktop app from 15 to 27 December, on fewer than 10% of Free, Pro, Max and Ultra accounts, Anthropic says. It collected details of hardware, system and network, whether a VPN or proxy was in use, and device identifiers. By Anthropic's account these were hashed, that is, turned into a scrambled code, on the computer before they were sent, except for one key that the app itself had created, which was hashed before it was stored. Anthropic says the test did not read chats or documents.

The researcher Lukasz Olejnik says that Sift's code in the desktop app and on the website sends the account ID and almost 80 details of the device. It loads from an Anthropic address, he says, so blockers may miss that the data goes to another company.

The Hacker News also reports a second check, made to collect 23 details of the browser and the device. It has since been removed from Claude Desktop.

## Who is affected

For the location: people who gave the Claude app on iOS or Android access to it, in versions released between September 2025 and July 2026. For the titles: users of Claude on the web and in the desktop app, on all plans (June 2024 to December 2026); of Claude Code on the web (January to May 2026) and in the desktop app (January to December 2026); and of Claude Duet on the web and in the desktop app (September to December 2026). Anthropic's list names no phone app there. It excludes the API and Claude Code in the terminal, among others.

## What a person can do

- On a phone, update Claude to version 1.260709 or later, and install the coming update that removes the device check's code.
- Look in the phone's settings at whether Claude has access to location, and take it away if it is not needed. Anthropic says that the mobile app's access is managed there.
- On the web, refresh open tabs. On a computer, update and restart Claude Desktop.

For the device check, Anthropic says that nobody needs to do anything to have the data deleted, and that it keeps some only where the law requires it.

## What is disputed or not known

Anthropic does not say what the check in the phone apps collected, when, or from how many people. The outside analyses read for this item are of the desktop and web versions. Anthropic says that it is still looking into what went to Sift and is auditing what it shares with other companies. It also says that Sift has assured it that the titles are not used to train Sift's models. None of the sources carries a statement by Sift.

Anthropic itself says that the code of the device check was "broader than the test required" and could have reached data that it did not collect. In an offline test of the Windows version WildVariable01 counted 153 system queries. CyberInsider writes that they also covered local user names and counts of keyboard and mouse activity.

The cryptographer Nadim Kobeissi accuses Anthropic of minimising its accountability, and the AI researcher Delip Rao says it has become "a mass surveillance company". Anthropic says that its aim was to stop fake accounts made in bulk, and that it will look for ways to be more open about such tests.

Datapavan is developed with the help of Claude, and this item was drafted with it too.

## Sources

- Anthropic, [Chat titles and location data erroneously shared with our fraud prevention provider](https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider), last changed on 1 January 2027.
- The Hacker News, [Anthropic Removes Hidden Claude Desktop Fingerprinting Module, Disables Similar Android and iOS Code](https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html), 29 December 2026, updated since.
- Anthropic, [Removing a fraud prevention test from Claude](https://support.claude.com/en/articles/19289096-removing-a-fraud-prevention-test-from-claude), last changed on 29 December 2026.
- CyberInsider, [Anthropic rolls back Claude fingerprinting, pledges to delete user data](https://cyberinsider.com/anthropic-removes-claude-desktop-device-fingerprinting/), 29 December 2026.
- Anthropic, [Does Claude use my location?](https://privacy.claude.com/en/articles/11186740-does-claude-use-my-location), read on 1 January 2027.
