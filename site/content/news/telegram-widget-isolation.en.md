---
title: "Telegram isolates bots' message widgets on Android after a reported flaw that its chief executive denies"
date: 2026-11-12
categories: ["flaws"]
params:
  head: "Telegram isolates bots' widgets on Android after flaw report"
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Telegram's new widgets let bots send small programs that run inside a chat on the user's device. Two days after bots could send them, an account called V12 posted a video claiming that any message could now run code. Telegram's published source for Android 13.2.2 then moved the widget engine into an isolated process of its own with a system-call filter. A security company, NebuSec, says it got code past that filter in two ways, shown on a test server."
  why: "A bot's widget code runs on the phone itself, so its safety rests on Telegram's sandbox; for now, only approved bots can send widgets on the live service."
  disputed: "Pavel Durov, Telegram's chief executive, wrote that the issue does not exist, that no one could be hacked just by receiving a message because a user first had to start a third-party service, and that even that was fully patched on the server side; his post came before NebuSec's claim. NebuSec is holding back the bugs' details for now and does not say what the code could reach. In the published 13.2.2 source, the filter blocks new processes but only records the other listed calls, The Hacker News found."
---

## Background

In November 2026 Telegram introduced widgets: small interactive blocks that bots send inside chat messages. Telegram's documentation says a widget's JavaScript runs on the user's device in QuickJS, a small JavaScript engine, never in a browser, in a sandbox with no network access, and that in the production service widgets currently work only in the private chat with the bot; the rest works on Telegram's test server.

## What happened

Bots could start sending widgets in the week before 17 November, The Hacker News reports. Two days later, an account called V12 posted a video on X claiming that any Telegram message could now be used to run code remotely. Telegram said the problem in that first demonstration had been fixed and the fix had reached all users.

On 12 November 2026 Telegram published the source code of Telegram for Android 13.2.2 (7303). In it, the widget engine runs as a separate service in an isolated process; a comment in the app's manifest reads "no permissions, files or network; one process for every widget". The engine also got a seccomp filter, which can block or record the system calls the process makes.

On 13 November Pavel Durov, Telegram's chief executive, posted about the "alleged RCE in new TG Android/Windows widgets": "The issue doesn't exist. No one could be hacked just by receiving a message. You had to actively start a third-party service first." He added that even that was fully patched on the server side.

Later, a security company, NebuSec, published a technical analysis saying its researchers got code running outside the new filter in two ways: one through a widget bug the filter does not cover, the other by chaining a widget bug with a bug in the phone's kernel. In their video, a bot's widget on 13.2.2 (7303) bypasses the filter and opens the phone's calculator; they ran it on a Telegram test server, since only approved bots can send widgets on the live service. The Hacker News reported this on 17 November.

## Who is affected

Users of Telegram for Android (and, by Durov's post, the Windows app) who receive widgets from bots. A contributor to the telegram-bot-api project wrote that general bots are currently not allowed to use widgets even in private chats; The Hacker News found no later message saying the limit had been lifted.

## What a person can do

Telegram's chief executive says the issue was fully patched on Telegram's servers. Kaspersky, reported by The Hacker News, said it detected suspected exploitation of a widget flaw when people visited some Telegram channels, in which a script downloaded the WebRAT malware, and advised not running widgets until a fix is released. Its warning names neither the flaw nor the version affected.

## What is disputed or not known

Durov says the issue does not exist; his post came before NebuSec's demonstration. NebuSec is holding back the details, names no CVE, does not say whether it reported the bugs to Telegram, and does not say what its code could reach beyond opening the calculator, or whether the user first had to start the bot or tap the widget. The Hacker News found that in the published 13.2.2 source the filter is set to an audit mode: it still blocks starting new programs or processes, but only records the other listed calls and lets them run. The published code confirms this, with the comment "Audit for now". Whether the version people install uses the same setting is not shown, and no fixed version is listed. Kaspersky's report does not link the activity it saw to either demonstration.

## Sources

- Telegram, [update to 13.2.2 (7303)](https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335), Telegram-Android repository on GitHub, 12 November 2026.
- The Hacker News, [Researchers Claim Two RCE Exploits That Bypass Telegram's New Android Defenses](https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html), 17 November 2026.
- Pavel Durov, [post on his Telegram channel](https://t.me/s/durov/560), 13 November 2026.
- Telegram, [Telegram Widgets](https://core.telegram.org/bots/widgets), read 21 December 2026.
