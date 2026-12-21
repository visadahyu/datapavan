---
title: "Telegram isolates bots' message widgets on Android after a reported flaw that its chief executive denies"
date: 2026-11-12
categories: ["flaws"]
params:
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Telegram's new widgets let bots send small programs that run inside a chat on the user's device. Two days after bots could send them, an account called V12 posted a video claiming that any message could now run code. Telegram's published source for Android 13.2.2 then moved the widget engine into an isolated process of its own with a system-call filter. A security company, NebuSec, says it got code past that filter in two ways, shown on a test server."
  why: "A bot's widget code runs on the phone itself, so its safety rests on Telegram's sandbox; for now, only approved bots can send widgets on the live service."
  disputed: "Pavel Durov, Telegram's chief executive, wrote that the issue does not exist, that no one could be hacked just by receiving a message because a user first had to start a third-party service, and that even that was fully patched on the server side; his post came before NebuSec's claim. NebuSec is holding back the bugs' details for now and does not say what the code could reach. In the published 13.2.2 source, the filter blocks new processes but only records the other listed calls, The Hacker News found."
---
