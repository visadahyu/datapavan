---
title: "Citizen Lab finds a zero-click exploit for WeChat on Android that Candiru appears to have produced; fixed in 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  head: "WeChat for Android: zero-click exploit, fixed in 8.0.80"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab reported on 17 December that the spyware company Candiru appears to have produced an exploit that ran code inside WeChat for Android with the app's full privileges. A crafted avatar URL and a friend request set off two bugs on WeChat's servers and four in the app, one of them in an out-of-date copy of the SQLCipher library; the victim only had to open WeChat or return to it. Citizen Lab found the exploit's console and logs on a server that appeared to be operated by Candiru. The logs showed the exploit fired at numbers in Israel, Finland, China and Yemen, but Citizen Lab assesses that the server was likely not used by a Candiru customer and may have served development, testing or product demonstrations."
  why: "Citizen Lab told Tencent on 1 October and verified that the chain was blocked on WeChat's servers by 10 October. It found the app vulnerable when installed from Google Play too. The app's fixes came first in a re-release of 8.0.79, then in 8.0.80 and later. Citizen Lab urges installing the latest updates; The Hacker News advises checking for 8.0.80 or newer, since 8.0.79 alone does not show which build a phone runs. Ignoring or declining the friend request was no protection."
  disputed: "Tencent told WIRED, as The Hacker News reports, that the impact was limited, a full fix is in place and users need do nothing; it gave no numbers. Neither the logs nor Citizen Lab's report show that any phone was infected, and whether a customer ever used the exploit against real people is not known. Integrity Partners, which bought Candiru's assets in 2025, did not respond to WIRED."
---

## Background

WeChat and its sister app Weixin, for users in mainland China, are messaging apps that also handle calls, payments, games and third-party mini apps; Tencent, their developer, says they exceed 1.4 billion monthly users. Candiru is a spyware company. A zero-click exploit is one that needs no tap or reply from its target.

## What happened

On 17 December 2026 Citizen Lab, at the University of Toronto, published a report called BADFRIEND. In late September 2026, while tracking Candiru's servers for an earlier report, its researchers found a server in Israel showing a page titled "Panel – WeChat Server". The panel appeared to let any visitor fire an exploit at any WeChat number; Citizen Lab did not test that, but the panel exposed logs from which the bugs used were largely clear. Citizen Lab then ran the full chain itself against WeChat 8.0.79 from WeChat's website and 8.0.77 from Google Play, and got its own code to run.

The chain had six steps and used two bugs on WeChat's servers and four in the Android app:

1. The attacker set their public avatar URL to text with quote characters, which the server accepted.
2. The attacker sent the target a friend request. The server copied the raw URL into the message it sent, letting the attacker add a field of their own.
3. The target's app placed that field into a database query without escaping it, letting the attacker inject database commands.
4. A flaw in WeChat's out-of-date copy of the SQLCipher library, fixed by SQLCipher in version 4.15.0 on 28 April 2026 (CVE-2026-51936), let those commands write to the app's database and queue files for download from the attacker's server.
5. When the target opened WeChat or returned to it, the downloads ran; a path bug and a faulty integrity check let them replace parts of XWeb, WeChat's built-in web component.
6. The next time WeChat was opened, it loaded the attacker's version, whose code then ran with all of WeChat's privileges.

Citizen Lab says the only action needed from the target was opening WeChat or bringing it to the foreground. The replaced XWeb loaded by itself, though, only on an account that had once opened a WeChat mini app, a flag WeChat's servers keep; on a fresh account it did not. The Hacker News notes that ignoring or declining the friend request was no defence.

Citizen Lab told Tencent on 1 October 2026. Client fixes first appeared in a re-released 8.0.79 build dated 8 October; on 10 October Citizen Lab verified that the server-side issues had been mitigated or fixed; and the first regular release with the fixes, 8.0.80, came out on 28 October.

## Who is affected

The chain targets WeChat for Android. Citizen Lab confirmed it against 8.0.79 from WeChat's website and 8.0.77 from Google Play. The panel's logs showed the exploit fired at phone numbers in Israel, Finland, China and Yemen. The report does not say how far back the vulnerable versions go.

## What a person can do

Citizen Lab urges all users to install the latest WeChat updates. The Hacker News points out that a version number of 8.0.79 does not show whether a phone runs the original or the fixed re-release, and that being on 8.0.80 or later is the safer check.

## What is disputed or not known

Citizen Lab assesses that the server it found was probably not used by a Candiru customer and may have served development, testing or demonstrations; neither its logs nor its report show that any phone was infected, and whether a customer ever used the exploit against real people is not known. Tencent told WIRED, as The Hacker News reports, that "the impact was limited", that a full fix is in place and that users need do nothing; it gave no numbers. Integrity Partners, which bought Candiru's assets in 2025, did not respond to WIRED. The Hacker News adds that the report does not say whether the server-side changes alone fully protect phones still on older builds.

## Sources

- Citizen Lab, [BADFRIEND: A Look at Candiru's In-the-Wild Zero-Click Exploit Against Android WeChat Users](https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/) (Report 197), 17 December 2026.
- The Hacker News, [Candiru-Linked WeChat Exploit Enabled Zero-Click Code Execution on Android via Friend Requests](https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html), 17 December 2026.
