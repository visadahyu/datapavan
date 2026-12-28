---
title: "Which Android privacy tool does what?"
description: "Datapavan, TrackerControl, PCAPdroid, εxodus, NetGuard and RethinkDNS side by side: what each shows, blocks and costs, and when another one is the better choice."
wide: true
---

Six open-source tools show what the apps on an Android phone do, and each does a different part of it. This page sets them
side by side. **We make one of them, Datapavan, so read it with that in mind.** What it says of the others comes from their
makers' own pages and published code, read twice over on 23 December 2026, and is linked below. If a line
is wrong or out of date, [tell us](https://github.com/visadahyu/datapavan/issues), and we will correct it.

## Which one to choose

- **To see which tracking companies your apps contact, and to block them simply:** TrackerControl, from F-Droid or GitHub.
- **To look into the traffic itself,** connection by connection, or to save it for study: PCAPdroid.
- **To look up an app before you install it:** the reports of εxodus, in your browser.
- **To cut an app off from the internet:** NetGuard.
- **For the most in one app** (encrypted DNS with blocklists, a firewall and WireGuard): RethinkDNS.
- **To see what every app may reach, how much it sends, and whether a VPN app that it knows carries an official key, and to
  be led to the settings that limit it, with an app that has no internet access itself:** Datapavan Basic.
- **To see where your apps connect while your circumvention tool keeps working beside it, in its proxy mode:** Datapavan
  Advanced. It is a VPN itself, so a tool that runs as a VPN stops when you turn
  Datapavan Advanced on.

You can use more than one. Only one app at a time can hold Android's VPN slot, but Datapavan Basic and the reports of
εxodus do not use it.

## Where Datapavan is behind

Datapavan is the youngest of the six. Both editions are previews: nobody outside the project has reviewed their code or
their security yet. One person maintains it. It is on neither Google Play nor F-Droid yet. It is tested on Samsung
phones and on Android emulators only. Datapavan Advanced 0.2.2 repairs five weaknesses of 0.2.1, some of them not
wholly: if you have that version, please update. [The
changelog](https://github.com/visadahyu/datapavan/blob/main/CHANGELOG.md) says, under "Security", what stays open. Since
then we found two faults that 0.2.2 still has, under "Known" there: when its VPN is set up again, as when you leave an
app out, a piece of what apps are downloading at that moment can go past it, and such a download can stand still for
good. The next release mends both. Datapavan Advanced blocks the hosts of known trackers and nothing else: no blocking
per app and no lists of your own. If that is what you need, take one of the others.

## Side by side

| | Datapavan Basic | Datapavan Advanced | TrackerControl | PCAPdroid | εxodus | NetGuard | RethinkDNS |
|---|---|---|---|---|---|---|---|
| Reads apps' code for trackers | On the phone | On the phone | On the phone | No | On its server; the app fetches the reports | No | No |
| Shows how much each app sent | Yes, from Android's count | Yes | No | Yes, while it captures | No | Yes, if you turn it on | Yes |
| Shows where each app connects | No | Yes | Yes, the tracking companies; every host if you turn the log on | Yes, while it captures | No | Yes, if you turn it on; the full log is paid | Yes |
| Blocks | No | Known trackers, if you turn it on | Trackers, by lists, or an app's whole internet; less in the Google Play build | Paid: by app, domain or address, and malicious hosts | No | By app; by address, paid; by a hosts list, not in the Google Play build | By app, domain or address, and by lists; in the Google Play build, lists only through its DNS server |
| Decrypts traffic | Never | Never | No | Yes, with an add-on and a certificate; for most apps only with root | No | No | Not described |
| Checks that a VPN app is genuine | Yes, the apps it knows | Yes, the apps it knows | No | No | No | No | No |
| Uses Android's VPN slot | No | Yes | Yes | Yes, but not with root | No | Yes | Yes |
| Works beside another VPN or proxy tool | Yes | A tool in proxy mode; or WireGuard of its own | WireGuard of its own, or a SOCKS5 proxy for TCP | With root; without it, a SOCKS5 proxy for TCP | Yes | A SOCKS5 proxy for TCP | WireGuard of its own, several at once; SOCKS5 and HTTP proxies |
| Has internet permission | No | Yes | Yes | Yes | Yes | Yes | Yes |
| What it sends by itself, as it comes | Nothing | The names your apps look up, encrypted whenever an encrypted way answers, to DNS servers you can change; and each time its VPN starts, a request for a key, which shows one of those servers your address but no name | Nothing about your apps; it fetches its tracker list | Nothing | The list of your installed apps, after you agree | Nothing about your apps | The names your apps look up, encrypted, to DNS servers you can change; its settings name more |
| Keeps a history on the phone | Of what you changed, never of connections | Of what you changed; of connections only if you turn it on | Of trackers contacted, until you clear it | Only what you save | The last reports | If you turn it on | Yes, seven days unless you change it |
| Needs root | No | No | No | No; it does more with root | No | No | No |
| Price | Free | Free | Free | Free; the firewall, malware detection and one file format are paid | Free | Free; the full log, rules by address and other extras are paid | Free; its own VPN service is paid |
| Licence | Apache 2.0 | Apache 2.0 | GPL 3 | GPL 3 or later | GPL 3 | GPL 3 or later | Apache 2.0 |
| Where to get it | Its site, GitHub | Its site, GitHub | F-Droid, IzzyOnDroid, GitHub; reduced on Google Play | Google Play, F-Droid, GitHub | Google Play, F-Droid, GitHub; the reports on the web | GitHub, F-Droid; reduced on Google Play | F-Droid, GitHub, its site; reduced on Google Play |
| Oldest Android | 10 | 10 | 6 | 6 | 7 | 6 | 6 |
| First release | 2026 | 2026 | 2019 | 2019 | 2018 | 2015 | 2020 |
| Security review by others | None yet | None yet | None found | None found | None found | None found | None yet, says its FAQ |
| Version read | 0.2.2 | 0.2.2 | 2026.11.01 | 2.0.5 | 3.4.1 | 2.337 | 0.5.8 |

"As it comes" means with the settings it has right after you install it. "None found" means that we found none named on the maker's own pages, not that there is none. Two other apps check signing
keys and little else: [Verified Apps](https://github.com/privacyguides/verified-apps-android) and
[AppVerifier](https://github.com/soupslurpr/AppVerifier); the certificates that Datapavan knows are
[on a page of their own](../genuine-vpn/).

## The others, one by one

**TrackerControl** reads the code of your apps for known trackers and shows which tracking companies each one contacts, and
in which countries. The build on Google Play, TrackerControl Slim, analyses as much but blocks
only what one list, DuckDuckGo's, marks as safe to block, so take the build from F-Droid or GitHub. It does not decrypt traffic, by design.
([Source and README](https://github.com/TrackerControl/tracker-control-android),
[F-Droid](https://f-droid.org/en/packages/net.kollnig.missioncontrol.fdroid/))

**PCAPdroid** shows the most about a single connection, and can save traffic in a file that tools such as Wireshark read. It
is the only one of the six that offers to decrypt traffic, for people who test apps: it takes an add-on and a certificate,
and for most apps a rooted phone. With root it also runs beside another VPN.
([README](https://github.com/emanuele-f/PCAPdroid), [user guide](https://emanuele-f.github.io/PCAPdroid/))

**εxodus** is a non-profit's website that reads the code of apps on its own server and publishes what it finds.
TrackerControl and Datapavan both use its list of trackers. Its Android app reads no code on the phone: after you agree, it
sends the list of your installed apps to the server and shows the reports there are, sometimes of another version than
yours.
([Reports](https://reports.exodus-privacy.eu.org/), [the app](https://github.com/Exodus-Privacy/exodus-android-app))

**NetGuard** is the oldest, a firewall for each app, with rules that can depend on Wi-Fi, mobile data and
whether the screen is on. Blocking an app is
free. Its list of blocked hosts is missing from the Google Play build.
([README](https://github.com/M66B/NetGuard), [FAQ](https://github.com/M66B/NetGuard/blob/master/FAQ.md))

**RethinkDNS** does the most in one app: encrypted DNS, blocklists, a firewall for apps, domains and addresses, and several
WireGuard tunnels at once. The Google Play build has no blocklists on the phone. Its settings have switches for what else it
asks servers about, such as the icons of sites and who runs an address.
([README](https://github.com/celzero/rethink-app), [FAQ](https://rethinkdns.com/faq))

There are other good tools. This page keeps to open-source ones that show what your apps do;
[the main page](../) compares by kind, with DuckDuckGo's App Tracking Protection and AdGuard among them.
