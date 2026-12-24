---
title: "What do the apps on my phone send, and to whom?"
description: "How to see on Android, without root, how much each app sends, where it connects and which trackers it carries, and what no tool can tell you."
---

On an ordinary Android phone, without root, you can find out three things about an app: how much it sends, where it
connects, and which known trackers are in its code. What you usually cannot see is what is inside. Nearly everything
an app sends is encrypted, and that protects you too.

This page says how to see each of the three, with Android alone, with Datapavan or with other tools, and what the
answers mean. Checked on 23 December 2026. If something here is wrong or out of date,
[tell us](https://github.com/visadahyu/datapavan/issues).

## How much: your phone already counts

Android counts what each app uses on mobile data and Wi-Fi. In Settings, open the app's own page and look for its data
use; the exact name depends on the phone's maker. It shows one amount, and how much of it was in the background, but not
what was sent apart from what was received.

[Datapavan Basic](../) reads the same count, once you give it usage access, and shows what each app **sent** and what it
received in the last 7 or 30 days. It can also check one activity: it reads the count, you use the app, and it reads the
count again.

The count has a gap: a file that Android's own download service fetches for an app, and the notifications that arrive
through the phone's push service, can be counted under a system app instead.

A large number is not proof of anything. A photo backup sends a lot because you asked it to. These are worth a second
look:

- an app that sent much while you only watched or scrolled;
- an app you have not opened for months that still sends;
- an app whose job needs no internet at all.

## To whom: a VPN that stays on the phone

Android has no screen that shows where an app connects. Another app can show it by taking the phone's VPN slot and passing
the traffic on from the phone itself, with no server in between. Datapavan Advanced works this way, and so do
TrackerControl, PCAPdroid, NetGuard and RethinkDNS. [They differ in what they do with it](../compare/).

You then see the name or the address of each server and when the app connected, and, in most of them, how much passed.
Three limits:

- **One VPN at a time.** Android runs only one, so your usual VPN is off meanwhile, unless the tool can pass your apps on
  through it.
- **Apps can tell that a VPN is on,** and a few refuse to work.
- **A server's name is a clue, not an answer.** Many companies rent the same large clouds, and one company can run
  servers for good and bad reasons alike.

## Which trackers: what is in the code

Many apps carry code from advertising and analytics companies. It has names that a scanner can recognise. Datapavan Basic
reads the code of the apps on your phone and compares it with the list of [εxodus](https://exodus-privacy.eu.org/) and a
list of its own. εxodus itself publishes [reports](https://reports.exodus-privacy.eu.org/) on many apps, so you can look
before you install.

A tracker in the code is not a tracker at work: it may never run. And one that is renamed or loaded later is missed.
Finding nothing is not proof that nothing is there.

## What a tool cannot tell you

No tool that does not decrypt can say "this app sent your contacts". It sees that something went, how much,
when and where to. Datapavan never decrypts what apps send. Some tools can, for some apps, with extra steps that lower the
phone's protection while they last; that is work for people who test apps.

You can still work from the other side: **take away what an app may read.** An app that was never allowed to use your
contacts, your location or your microphone cannot read them on this phone. That does not cover everything. Your network address
still gives away roughly where you are, and people who have your number may share their contacts with the same company.

## An example from our own phone

On one day in November 2026 we looked at one version of a bank's app, on the project's own phone, for a few minutes. When
it was opened, it read the clipboard, where a copied password or code may still be. While it was in use, it connected to
the bank's server and also to two marketing services. The connections were encrypted, so we do not know what they
carried. [The whole finding](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md) says how it
was measured and what was not checked.

That is what such a look can give you: not a secret caught on its way out, but a picture of who hears from the app.

## Where to begin

1. **Take away what an app does not need:** the microphone, the camera, the location, the contacts. If something you want
   then stops working, allow that one again in Settings.
2. **Remove the apps you have forgotten.** They can still hold permissions and use data.
3. **Look at how much data the rest used** in the last 30 days, and begin at the top of the list.
4. **For the few you wonder about, look at where they connect,** for a day of ordinary use.
5. **Then decide:** keep the app, stop its background data in Settings, block its trackers, or use its website instead.
