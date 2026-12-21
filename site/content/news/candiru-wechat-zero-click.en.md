---
title: "Citizen Lab finds a zero-click exploit for WeChat on Android that Candiru appears to have produced; fixed in 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab reported on 17 December that the spyware company Candiru appears to have produced an exploit that ran code inside WeChat for Android with the app's full privileges. A crafted avatar URL and a friend request set off two bugs on WeChat's servers and four in the app, one of them in an out-of-date copy of the SQLCipher library; the victim only had to open WeChat or return to it. Citizen Lab found the exploit's console and logs on a server that appeared to be operated by Candiru. The logs showed the exploit fired at numbers in Israel, Finland, China and Yemen, but Citizen Lab assesses that the server was likely not used by a Candiru customer and may have served development, testing or product demonstrations."
  why: "Citizen Lab told Tencent on 1 October and verified that the chain was blocked on WeChat's servers by 10 October. It found the app vulnerable when installed from Google Play too. The app's fixes came first in a re-release of 8.0.79, then in 8.0.80 and later. Citizen Lab urges installing the latest updates; The Hacker News advises checking for 8.0.80 or newer, since 8.0.79 alone does not show which build a phone runs. Ignoring or declining the friend request was no protection."
  disputed: "Tencent told WIRED, as The Hacker News reports, that the impact was limited, a full fix is in place and users need do nothing; it gave no numbers. Neither the logs nor Citizen Lab's report show that any phone was infected, and whether a customer ever used the exploit against real people is not known. Integrity Partners, which bought Candiru's assets in 2025, did not respond to WIRED."
---
