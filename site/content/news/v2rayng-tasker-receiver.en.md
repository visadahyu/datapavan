---
title: "v2rayNG's code still lets any app on the phone stop or start its VPN, after its maker declined a proposed fix"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG on GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "v2rayNG's receiver for Tasker, an automation app, is open to every app on the phone and asks for no permission, so, by its code, any installed app can turn v2rayNG's VPN off or on. Datapavan read the maker's public source on 19 December: the latest code, the 2.4.7 pre-release of 18 December, and the latest full release, 2.3.15, both still have it. A pull request that would have let users choose which apps may control it was opened in September and closed without being merged on 28 November."
  why: "If another app turns the VPN off, your apps connect without it, unless Android's Block connections without VPN setting is on. Turning on Always-on VPN and that setting for v2rayNG, and installing apps only from sources you trust, are what users can do. The effect was read in the code, not tested on a phone."
  disputed: "The maker, 2dust, answered in September that the change would add an unwanted restriction, that few users use automation, and that users who did not understand it would be left unable to use it. The pull request's author wrote, citing a confidential report whose source was not disclosed, that two government-affiliated apps in Russia already use the stop command; Datapavan has seen no evidence of this."
---
