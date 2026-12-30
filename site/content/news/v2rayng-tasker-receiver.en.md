---
title: "v2rayNG's code still lets any app on the phone stop or start its VPN, after its maker declined a proposed fix"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "v2rayNG's code lets any app on the phone stop its VPN"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG on GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "v2rayNG's receiver for Tasker, an automation app, is open to every app on the phone and asks for no permission, so, by its code, any installed app can turn v2rayNG's VPN off or on. Datapavan read the maker's public source on 19 December: the latest code, the 2.4.7 pre-release of 18 December, and the latest full release, 2.3.15, both still have it. A pull request that would have let users choose which apps may control it was opened in September and closed without being merged on 28 November."
  why: "If another app turns the VPN off, your apps connect without it, unless Android's Block connections without VPN setting is on. Turning on Always-on VPN and that setting for v2rayNG, and installing apps only from sources you trust, are what users can do. The effect was read in the code, not tested on a phone."
  disputed: "The maker, 2dust, answered in September that the change would add an unwanted restriction, that few users use automation, and that users who did not understand it would be left unable to use it. The pull request's author wrote, citing a confidential report whose source was not disclosed, that two government-affiliated apps in Russia already use the stop command; Datapavan has seen no evidence of this."
---

## Background

v2rayNG, by the developer 2dust, is an open-source V2Ray client for Android that supports the Xray and v2fly cores, published on GitHub. Like many apps, it can be controlled by automation apps such as Tasker, through a "receiver": a part of the app that accepts messages, called broadcasts, from other apps. Android lets an app declare such a receiver open to all apps, or require a permission so that only chosen apps can use it.

## What happened

On 7 September 2026 a contributor opened pull request #6206 in v2rayNG's repository. It said that the exported Locale/Tasker receiver accepts start and stop commands from other installed apps without authorisation, so an unrelated app can stop the user's VPN, and proposed a setting, off by default, to choose which automation apps may control v2rayNG. On 11 September 2dust answered, in Chinese; in the project's reading: thanks, but although the change is for security, it adds an artificial restriction that is not wanted; few users use automation, and the change would leave users who do not understand it unable to use it. 2dust closed the pull request without merging it on 28 November 2026.

Because the flaw was already public with the maker's answer, no private report was needed under the project's rules (ADR 0064). On 19 December 2026 Datapavan read the maker's public source through GitHub's API: the latest code, commit c149b06 of 18 December, the 2.4.7 pre-release, and the latest full release, 2.3.15 of 1 November 2026. It found:

- The app's manifest declares the receiver com.v2ray.ang.receiver.TaskerReceiver as exported, for the Locale/Tasker plug-in action, with no permission.
- The receiver reads a switch and a profile from the broadcast. With the switch off it stops v2rayNG's service; with it on, it starts the selected profile, or another saved profile named by its identifier. It does not check who sent the broadcast.
- Release 2.3.15 declares it the same way; the project had also read the shipped manifest of release 2.3.14 in November, with the same result.

So, by the code, any app installed on the phone, with no permission of its own, can send that broadcast and turn v2rayNG's VPN off, or on. This was read in the source, not tried on a phone.

## Who is affected

Users of v2rayNG on Android, in the versions read, and possibly forks that carry the same receiver, which were not checked. If another app turns the VPN off, the user's apps then connect directly, without the VPN, unless Android's "Block connections without VPN" setting stops them. Another app could also start the VPN, or switch it to another saved profile if it knows the profile's identifier.

## What a person can do

The project's findings page suggests: in Android's VPN settings (on many phones Network, then VPN, then the gear beside v2rayNG; the place varies by maker), turn on "Always-on VPN" and "Block connections without VPN", which Android built so that apps cannot connect while no VPN is up; watch for the VPN's key icon and v2rayNG's notification, since when they disappear the VPN is off; and install apps only from sources you trust. Whether the blocking setting holds when v2rayNG is stopped this way was not tested.

## What is disputed or not known

The maker considers the restriction unwanted, as above. The pull request's author wrote that a confidential report, whose source was not disclosed, says two government-affiliated apps in Russia already detect v2rayNG and send it the stop command; the pull request itself says its reproduction shows the mechanism, not who uses it. Datapavan has seen no evidence of such use. Not checked: the effect on a phone, whether "start" works from the background on Android 12 and later, and forks of v2rayNG. A separate report about another exported component, issue #6231, was closed as not planned on 7 December 2026.

## Sources

- Datapavan, [v2rayNG: in its source, any app on the phone can stop or start its VPN through its Tasker receiver](https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md), 19 December 2026.
- v2rayNG on GitHub, [pull request #6206: Add per-app access control for remote automation](https://github.com/2dust/v2rayNG/pull/6206), opened 7 September 2026, closed 28 November 2026.
- v2rayNG on GitHub, [the receiver's code at commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/receiver/TaskerReceiver.kt#L21-L41) and [the manifest's declaration](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/AndroidManifest.xml#L393-L401).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 December 2026.
