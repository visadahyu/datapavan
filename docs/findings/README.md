# Findings in other makers' apps

Datapavan studies how Android apps behave. These pages publish what the project found in apps it did not make, as
[ADR 0064](../decisions/0064-findings-in-other-makers-apps.md) sets out: an app's own behaviour (what it collects,
where it sends it, what it checks on the phone) is published directly; a flaw that others could use against an app's
users is told to a maker acting in good faith first, and published once the maker answers or 45 days have passed;
an app whose owner cannot be identified and that shows signs of harming on purpose goes to its store and its users,
not to its maker. [SECURITY.md](../../SECURITY.md) says this in short, for makers.

Each page names the app and the version, the date, the method (a test on the project's own phone, or a reading of
the maker's public source at a named commit), what it means for the app's users and what they can do, the maker's
answer where there is one, and what was not checked. No page carries exploit code, a secret found in an app, a
person's name, or a server that people use to get around censorship. Each finding is also an item in the website's
news, in eight languages ([ADR 0063](../decisions/0063-the-websites-news.md)).

A maker, or anyone, who thinks a page is wrong can say so through [data/CORRECTIONS.md](../../data/CORRECTIONS.md)
or at security@datapavan.org. A wrong page is corrected in place, with a dated note at its foot.

| Published | App | What | Basis | Page |
|---|---|---|---|---|
| 2026-12-19 | Blu (bank app) 3.11.0.40 | Reads the clipboard when opened; development hosts and a crash-reporting setting in the release build; two marketing services beside the bank's own server | Lab, 2026-11-12; ADR 0064, decision 1 | [blu-bank-app.md](blu-bank-app.md) |
| 2026-12-19 | Pars VPN ("Iran IP Connect") 1.11.1 | An open proxy on the phone, without a password, while it is connected | Lab, 2026-11-12, from the phone's shell; ADR 0064, decision 4 | [pars-vpn-open-proxy.md](pars-vpn-open-proxy.md) |
| 2026-12-19 | v2rayNG, up to 2.4.7 | In its source, any app can stop or start its VPN through its Tasker receiver | Public source at `c149b06`; public since pull request #6206 | [v2rayng-tasker-receiver.md](v2rayng-tasker-receiver.md) |
| 2026-12-19 | v2rayNG, NekoBox, FlClash, Clash Mi | Default resolvers for direct and own lookups run by Alibaba and Tencent | Public source at named commits; ADR 0064, decision 1 | [vpn-clients-default-dns.md](vpn-clients-default-dns.md) |
