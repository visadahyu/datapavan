---
title: "If someone may look through your phone"
description: "What Datapavan's setting Keep nothing on this phone keeps and does not, what it cannot hide, and what you can do before someone looks through your phone."
---

Someone may look through your phone: at a border or a checkpoint, or someone in your family, your partner or your
employer. Datapavan has one setting for this, **Keep nothing on this phone**. This page says what it keeps and what it
does not, what no app can hide, and what you can do before a search.

It describes version 0.2.2 of Datapavan Basic and Datapavan Advanced. If something here is wrong or unclear,
[tell us](https://github.com/visadahyu/datapavan/issues).

## The question

The first time you open either edition, it asks:

> Could someone else look through this phone? For example at a border or a checkpoint, or someone in your family,
> your partner or your employer.

"Yes" and "I'm not sure" turn on Keep nothing on this phone; "No" leaves it off. "I'm not sure" turns it on because
that is the safer mistake: leaving it off by mistake leaves things on the phone, while turning it on by mistake only
costs some conveniences. Before you answer, the screen says what the setting changes, what it costs and what it
cannot hide. You can change it at any time in Settings. Datapavan never reads your location, your SIM card or your
language to guess the answer, and nothing about it names a country.

Datapavan Basic checks nothing until you answer, so that it keeps nothing before you have chosen. Datapavan Basic and
Datapavan Advanced each have a switch of their own: if you have both, answer in each.

## What it keeps, and what it does not

The aim is that nothing useful is found in Datapavan, not that nothing is found. Datapavan's checks can be made again
from the phone at any time, so with this on it keeps no history of what you did or what other apps did.

**In both editions**, with it on:

- The plan's history, the sensor review and the results of the last check of your apps stay in memory only. They go
  when the screen turns off or the app stops. Leaving Datapavan to change something in Android's settings keeps them,
  so you can still undo a change until the screen turns off.
- When the screen turns off, Datapavan's screens close, and nothing of an app you looked at comes back.
- On Android 14 and later, Android may tell an app in the background only later that the screen turned off. Both of
  these then happen when you next open Datapavan or when Android ends it, which can be hours later.
- Datapavan leaves the list of recent apps once you leave it.
- In Datapavan Basic, the phones that you let it remember from a check from a second phone stay in memory only, and go
  at the same moment as the plan's history. Turning the setting on deletes those that it remembered before.
- Keyboards are asked not to learn from what you type in Datapavan. Some keyboards ignore this.
- A value you copy, such as a fingerprint or a password, is marked as sensitive, so that the clipboard's preview
  does not show it (Android 13 and later).
- No other phone can recognise this one at a later check from a second phone. Whoever checks this phone gets an answer
  for that one time. If you let a phone recognise this one before, turning this on ends that, and at its next check
  that phone says that it does not recognise this one. The page with the digits looks the same with this setting on
  and off. But if somebody wants you to tap "Let that phone recognise this one", the next page says that this phone
  cannot do that. So someone who insists, or who checks often, can guess that the setting is on.

**In Datapavan Advanced**, also:

- The connection log keeps nothing, whatever you chose before, and "Log where apps connect through your tool,
  WireGuard or a proxy" is off.
- Now, the screen of what apps are doing, shows only what happened since the screen last turned on, and only after
  you enter Datapavan Advanced's own code. A phone handed over after it was locked shows nothing from before.
- Where your circumvention tool was found is looked up again at each start, so a tool you uninstalled leaves no trace.
- If you choose to see more of one app or one tool in Now, that choice lasts until the screen turns off, and nothing
  of it is recorded.
- The summary notification is off. Datapavan Advanced then shows a notification only to tell you something about its
  VPN, such as apps held until you unlock the phone: it names no app or tool, and the lock screen shows only its title.
  The Quick Settings tile shows only on or off.
- The page "The last seven days" and the letter to an app's maker are not there, since both are made from what was
  recorded.
- If you chose what newly installed apps may do, the list by which Datapavan knows a new app stays in memory only. An
  app that you install while Datapavan Advanced's VPN is off then counts as one that was there before, and your choice
  for new apps does not hold for it.

**What it keeps**, because it cannot work without it:

- the switch itself, your appearance and language settings, and the data packs, which are public lists;
- in Datapavan Advanced: the apps you send through your circumvention tool and the password Datapavan made for it, the
  apps you leave out of Datapavan's VPN, tracker blocking's settings and the trackers you allowed, which apps you gave
  less internet and what you chose for new ones, your DNS settings, and the choice to send apps through a network's
  own proxy. You see them only after entering Datapavan Advanced's code, and "Delete everything now" deletes them.
  They are kept in one file, encrypted under a key that Android's keystore keeps, so a copy of the phone's files shows
  nothing of them unless whoever made it can run code as Datapavan Advanced on that phone;
- in Datapavan Advanced, your WireGuard configurations, encrypted under a key in the phone's secure hardware that
  opens only while the phone is unlocked. If Datapavan starts again while the phone is locked, the apps that go
  through them wait until you unlock it.
- in Datapavan Advanced, a few things about its VPN itself, such as how many times in a row it came back by itself and,
  on Android 10, how often Android was asked which app a connection belongs to. They name no app, but show when the
  VPN last ran.

## What it cannot hide

- **That Datapavan is installed.** Without root, no app can hide itself. Android's list of apps shows Datapavan.
  Android's own records can show that you used it: screen time, battery and data use, and the recently opened apps.
- **That Datapavan Advanced is a VPN.** While it runs, Android shows its key icon. Once you have let it set up its
  VPN, Android's VPN settings name it, even while it is off.
- **That this setting is on.** Anyone who has your unlocked phone can open Datapavan's settings and see it.
- **Where your circumvention tool connects.** While it runs, Now shows where it connects until the screen turns off,
  for ten minutes after each connection ends: its servers, bridges and relays, and the sites it reaches directly for
  the apps you send through it. This is behind Datapavan Advanced's own code. Someone who gets the code sees them, and
  could have a bridge or a server blocked for everyone who uses it.
- **That Datapavan Basic used the camera.** If you check another phone and let Datapavan Basic read its codes with the
  camera, Android notes that, and from Android 12 on shows it in its settings for a while.

It also costs a little: you can undo a change only until the screen turns off, each check of your apps reads every
app again, and Datapavan Advanced asks for its code each time you come back to it. On a 2019 mid-range phone with about
400 apps, counting Android's own, each check took about 15 seconds, and up to about 20 seconds in the first starts after an install or update.
More apps take longer.

Datapavan offers no disguised icon or name. It would change only the launcher: Android's settings, the battery and
data use screens, notifications and, for Datapavan Advanced, the VPN would still show the real name, and a disguise
that is found can look worse than an ordinary security app in plain sight.

## Datapavan Advanced's own code

With Keep nothing on this phone, Datapavan Advanced has a code of its own, which your phone's unlock code does not
open, so that a phone unlocked under pressure does not open it too. It is at least 6 digits or letters, and it is
never stored. It locks when the screen turns off and as soon as you leave its screens. After five wrong codes each try
waits longer; nothing is deleted after wrong codes. It is not a fingerprint or a face on purpose: those are easier to
force than a code. If you forget it, "Forgot the code" offers only to delete what it protects.

### Adding a WireGuard configuration from a file

To choose a file, a picture or a photo, you leave Datapavan for a screen of Android's. Datapavan Advanced locks as you
leave, and asks for its code before it shows what you chose.

- **While you choose, the list of recent apps can show Datapavan,** with the names of your files or the camera's
  picture of the code. If you leave Android's screen with the Home button, it stays open behind until the phone's
  screen turns off.
- **Android's picture picker can cover only a part of Datapavan's page.** Then Datapavan does not lock: it is still
  open beneath the picker, and asks for no code. Do not hand over the phone there.
- **In two cases Android's screen can still be open after the phone was locked and unlocked again:** on Android 14 and
  later with Datapavan's VPN off, above all if you went to another app meanwhile; and where Android closed Datapavan
  to free memory. Whoever holds the unlocked phone can then see that you were choosing a file, and the names of your
  files. Datapavan itself stays locked. Go back from Android's screen before you put the phone down.
- **The file itself stays where your browser saved it, and it holds the private key.** So does a picture of the code.
  Once the configuration's server answered for the first time, and while you are still on the page, Datapavan can
  offer to delete the file, if it lies in the phone's own storage. With this setting on, that offer seldom comes,
  since leaving the page ends it. Then delete the file or the picture yourself. A second download, a backup or a copy
  in a cloud stays.

## Uninstalling before a search

To leave no trace of Datapavan at all, remove it before the phone is looked through and install it again afterwards
from a source you trust. An APK file left in your downloads would be found too.

- Removing Datapavan Basic deletes its settings too. With Keep nothing on this phone off, it also deletes the plan's
  history and the sensor review.
- Removing Datapavan Advanced also deletes its own code and your WireGuard configurations. It forgets which apps go
  through your tool and which trackers you allowed. You would set them all again.
- Google Play keeps Datapavan Basic in your Google account's list of apps even after you remove it.

## Android's private space

On Android 15 and later, where your phone's maker offers it, Android's private space hides the apps installed in it
from the launcher, the recent apps, notifications and Settings while it is locked
([Android's documentation](https://source.android.com/docs/security/features/private-space)). Someone may still ask
you to open it.

- Datapavan Basic can go there, but it then checks only the apps inside the space, not the others on your phone.
- Datapavan Advanced does not suit it: the space's apps stop while it is locked, and a VPN covers only the apps of its
  own space.

## A panic app, and "Delete everything now"

With Keep nothing on this phone on, **"Delete everything now"** is in each edition's main menu and on Datapavan
Advanced's lock screen: one tap and one confirmation. It deletes everything Datapavan keeps but the switch, your
appearance and language settings, the data packs, Datapavan Advanced's own code and the panic app you connected, so
that whoever holds the phone afterwards cannot set a new code and look at Now. It also deletes your WireGuard
configurations and the keys that opened them. Apps you send through your tool or a WireGuard configuration keep going
that way until Datapavan Advanced's VPN stops, so that none of them goes out directly in the meantime.
What that needs, such as your tool's password, stays in memory until the VPN stops: turn the VPN off to delete it too.
Then you choose your apps again.
If Android starts the VPN again by itself before you do, as an always-on VPN does after the phone
restarts, it holds every app, so that none goes out directly, until you finish Datapavan Advanced's setup again: its
first line says so once you type its code.

Both editions also answer a **panic app**, such as [Ripple](https://guardianproject.info/code/panickit/), which can
send a signal from a button or a shortcut. You connect it yourself, from the panic app, and confirm it in Datapavan;
nothing connects it for you. Only the app you connected, checked by its package name and its signing certificate, can
make Datapavan delete everything. If Keep nothing on this phone is off and you chose that the signal deletes
everything, it also deletes the keys by which other phones recognise this one and, in Datapavan Basic, the phones that
it remembers. At its next check, a phone that could recognise this one then says that it does not. Datapavan Basic and
Datapavan Advanced each delete only their own. A signal from any other app only locks Datapavan Advanced, and does
nothing in Basic. Connecting a panic app always asks for Datapavan Advanced's code first, when one is set.

## Deleting in front of someone

Datapavan has no second code that deletes everything, no decoy code that opens an empty app, and no deletion after
wrong codes. With this setting on there is little left to delete at the moment of a search, and a deletion, if you
want one, can happen before it.

Some systems offer such a code for the whole phone: GrapheneOS has a duress PIN that wipes the phone when entered
([GrapheneOS](https://grapheneos.org/features)). Wiping a phone in front of a searcher can itself be charged: in 2025
a traveller whose phone was said to have been wiped this way during a border search was charged under a law against
destroying property to prevent its seizure, and pleaded not guilty
([Freedom of the Press Foundation](https://freedom.press/digisec/blog/protester-targeted-by-doj-over-phone-wiping-duress-passcode/)).
Datapavan does not recommend it either way; the choice is yours.
