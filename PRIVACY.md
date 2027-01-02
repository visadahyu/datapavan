# Privacy policy

- **Effective:** 2026-11-07
- **Updated:** 2026-12-09, with Datapavan Advanced's lines for 0.2.0, what the audit reads
  about the phone's identity (ADR 0056), the question both editions ask first (ADR 0047), the signs about Datapavan's
  own copy, with the screenshots and recordings Android tells it of (ADR 0040), and Advanced's notifications and
  network permissions; and 2026-12-15, with what 0.3.0 brings to both editions (ADRs 0060, 0061 and 0062): the sensor
  log, the grant over USB, the counts by kind of destination, the baseline and its flags, and the proofs of the
  transparency log; and 2026-12-19, with each app's last use of the clipboard, as Android records it, through the same
  grant (ADR 0060); and 2026-12-21, with what the sensor log counts as a call: your phone's own calls only (ADR 0060);
  and 2026-12-22, with what the time of a last use means, when Datapavan Advanced names the app that used the
  microphone or a camera, and what the permission granted over USB can open to an app built for it, which Datapavan is
  not (ADR 0060); and 2026-12-23, with the number of the release that brings what is marked "from 0.3.0" below, called
  0.2.2 here until that day: 0.2.2 is now a smaller update that comes first and has none of it; and the same day, with the
  numbers the baseline for each app holds (ADR 0061), with what the sensor log keeps of a day with calls, and that the connection log can show what your phone app and Google
  Play services send around a call (ADR 0060); and 2026-12-24, with what 0.2.2 changes in Datapavan Advanced: when a
  resolver's key is fetched, which names can go past the encrypted ways, what the summary says of data sent with no
  app's name, what of it goes through your default WireGuard configuration, what changes on Android 10, what stays in
  memory after "Delete everything now", and its new notices; and in both editions, what is asked of the phone's SIM;
  and 2026-12-25, with what the sensor log's record of a day says of the apps in it and what notifications can say of
  the microphone's and the cameras' use, each only if you turn it on (ADR 0060), with the question
  that Datapavan Advanced itself asks a resolver that is late to answer, and with what it keeps in memory of
  connections that apps keep open; and 2026-12-26, with the switch "Only Oblivious DoH", which 0.3.0 brings to
  Datapavan Advanced, with what that release reads of Android's own count of the traffic outside Datapavan's VPN, and
  with how long "Now" holds the sensor log (ADR 0060); and the same day, with what Datapavan Advanced keeps of Android's
  record of last use, how exact a time an app's page gives, and the yes that Datapavan asks for before it reads any of it
  (ADR 0060); and 2026-12-27, with what 0.3.0 counts of how an app sends, and what the connection log holds so that an
  app's days can be compared (ADRs 0037 and 0061); and 2026-12-28, with what happens to mail that you write to the project;
  and 2027-01-02, with what the release after 0.3.0 brings, each marked so: the check from a second phone with its camera and what stays
  after a yes (ADR 0071), less internet for an app, what new apps may do, the letter to a maker and the last seven days (ADRs 0067 to 0070), and what an app's page says of its connections (ADR 0073)
- **Responsible:** the Datapavan maintainer (mehdashti), until the Visadahyu Foundation is established

**Datapavan collects no data about you.**

## What this means in practice

- **No analytics, no crash reporting, no telemetry.** The app contains no third-party SDKs that could send data.
- **No accounts.** You never sign up and never give us anything, unless you choose to write to us ([Contact](#contact)).
- **No servers that receive user data.** The app contacts none. If you write to us, our mail server has your mail ([Contact](#contact)). The project's website, datapavan.org, is static and keeps no access log. It keeps no record of the downloads it serves either. Downloads from GitHub and app stores fall under those services' own policies.
- **Everything stays on your phone.** All analysis happens on the device. Datapavan's own data lives in app-private storage.
- **No backups leave the phone.** Android cloud backup and device-to-device transfer are disabled for Datapavan's data.
- **Uninstalling deletes Datapavan's data.**

## What Datapavan keeps on your phone

- **The remediation plan's journal.** For each change you make through the plan: the app's package
  name, the time, the screen it opened, and what the app held before and after (its sensitive
  permissions, special access and VPN permission, and whether it was enabled and installed). It lets
  you undo a change and see whether one has come back. The journal screen deletes it in one tap.
- **The strict sensor review:** which access each app had when you reviewed it.
- **Your settings:** the appearance, and before Android 13 the language you chose.
- **The tracker scan's results,** so that unchanged apps are not scanned again, and **data packs** you
  imported.
- **Signs about Datapavan's own copy, in memory only** (from 0.2.0): what each of its processes reads of itself to
  tell whether a debugger, another app that runs Datapavan inside itself, or a tool that changes how apps run is
  present, and how many screenshots Android said were taken of its screens since it started. They are shown on the
  page "Is this copy genuine?", never kept on disk and never sent.

- **Proofs of the transparency log you imported** (from 0.3.0): each one says that a file Datapavan published, such as
  one of its apps or a data pack, is in a public log of its releases. Datapavan reads its own installed app and the
  other edition's, where it is installed, to compare them with the proofs, and keeps no result; a proof itself says
  only which version is installed, which the phone shows anyway, so it is kept with "Keep nothing on this phone" too,
  as data packs are.

All of it stays in app-private storage and is never backed up or sent. Anyone who can open Datapavan on
your unlocked phone can see it, as they can see the rest of the app.

**"Keep nothing on this phone"** (in each edition's settings). Each edition asks first whether someone else could look
through this phone, about your situation and never about where you are: "Yes" and "I'm not sure" turn it on, "No"
leaves it off. Nothing on the phone, such as its location, its SIM or its language, is read to guess the answer.
Datapavan Basic checks nothing before you answer, so that it keeps nothing before you have chosen; until you answer,
Datapavan Advanced acts as if it were on. With it on, the plan's journal, the sensor review and the scan's results are
kept in memory only, and go when the screen turns off or the app stops (on Android 14 and later, with Datapavan in the
background, perhaps only when you next open it or Android ends it, which can be hours later); in Advanced the
connection log keeps nothing, where your tool was found is looked up again at each start, and the apps and tools you
chose to see one by one are kept in memory only, until the screen turns off. Turning it on deletes what it would not
have kept. It keeps a small file of its own that says whether it is on, which anyone who opens the settings can see
too. With it on, "Delete everything now" deletes everything Datapavan keeps but that switch, your appearance and
language settings, the data packs, the proofs you imported and the panic app you connected, in both editions; in
Advanced it also keeps Advanced's own code. While Advanced's VPN runs, what it needs to go on as before stays in memory until the VPN stops,
so that no app goes out directly meanwhile: turn the VPN off to delete that too. It holds which apps go through your
tool or a WireGuard configuration and which you left out, your tool with its password, the resolver and the proxies
you chose, and tracker blocking's settings with the scan's results; from the release after 0.3.0 also which apps you gave less internet. Android keeps a copy of that in its own memory, in
case Datapavan's process ends; a WireGuard configuration is not in the copy. Nothing of it is written to storage.

**A panic app you connect,** such as Ripple: Datapavan keeps its package name, the fingerprint of its signing
certificate and what its signal should do, to tell it from any other app. Datapavan's part that receives panic
signals is one of the parts, beside the app's icon, that other apps can start; it reads nothing they send but the
signal itself. Another, in Datapavan Advanced only, is what a long press on its Quick Settings tiles opens: it reads
nothing it is sent, and opens "Now" only after the phone is unlocked, behind Advanced's own code where one is set. The
tiles themselves can be started only by Android's Quick Settings. From 0.3.0, once you answered "No" to the question
above, other apps can also start the part of Datapavan Advanced that draws its home-screen widget: whatever it is sent, it
only draws the widget again.

**What the audit reads about the phone, and keeps nowhere.** Each audit asks the phone's secure hardware for a signed
statement of the bootloader's state and the security patch and, from Android 12 on phones that offer it, of the maker
and model the phone was set up with at the factory. It compares these with what the system states and, where the
hardware says the bootloader is unlocked or the system not verified, the system part's build with the vendor part's,
and reads whether developer options and debugging are on. When you open the list of apps the phone's software
installed, Datapavan asks Android, with no permission, whether the phone's default SIM can be read, its operator's
name, codes and country, whether it gives Datapavan special rights (carrier privileges), and whether airplane mode is
on. It never asks for your phone number or the SIM's own numbers. Datapavan never asks Android for the phone's IMEI or
serial number, which Android keeps from it. The hardware's statement can carry a number of the secure hardware itself;
Datapavan checks it and keeps none of it. From 0.3.0, while Datapavan Basic is open, Android also tells it whether the
microphone or a camera is in use, and not by which app; the overview shows that for as long as it is so. None of this is
kept or sent: each audit reads it again, and the SIM is read anew each time that list shows it.

**Android's record of each app's last use of the microphone and cameras, and of the clipboard** (from 0.3.0, only if you
grant it): if you give Datapavan the permission `GET_APP_OPS_STATS` once over USB from a computer, with its guide, and
then say yes in the app, each app's page shows when that app last used the microphone or a camera, as Android recorded
it (from Android 11, when that use began; on Android 10, when it ended): the time for 24 hours, then the day alone (in
Datapavan Advanced on Android 10 and 11, for the microphone and the cameras, the day alone from the start). For
the phone's own call apps it shows none, since their last use is your last call. The page of another app that records phone calls can still show when you last had one. The page also shows when Android last
recorded that app reading the clipboard (on Android 10, asking for it, even if refused) or being told that it changed:
the time only, never what the clipboard held, which Datapavan never reads. Of what an app's page shows Datapavan keeps
nothing: Android keeps that record, and Datapavan reads it when it shows it, one kind of use at a time, only the
microphone's, the cameras' and the clipboard's. Datapavan Advanced also reads the record as its sensor log sees the
microphone or a camera used, and keeps with that use the app or apps that it leaves possible, for 24 hours in memory;
and in your log, if you keep one, the app alone where it rules out every other. Datapavan reads nothing of the record
before your yes, and you can stop it in the app at any time; the names that it has by then stay with their uses. What it
keeps for this is your answer, and whether it ever had the permission. With "Keep nothing on this phone", an app's page
shows only what Android's own privacy screens show to anyone who unlocks the phone: the past 24 hours on Android 12 and
later, nothing on 10 and 11, and nothing of the clipboard, of which Android's screens show no record. Datapavan Basic
from Google Play does not ask for the permission.

**A check from a second phone** (from the release after 0.3.0): one phone, with Datapavan Basic, asks another one's secure
hardware how its system was started. Neither phone connects to anything of Datapavan's for it: 24 digits and a few
square codes go from screen to screen. **The phone that is checked** shows its answer only after you have read what is in
it and said yes. The answer holds whether the bootloader is locked, whose system was started and exactly which build of
it, on newer hardware a hash of the modules that its core loaded, Android's version and its security patches, the maker
and the model where the hardware confirms them, which edition and version of Datapavan answered, when the answer's key
was made, and that phone's certificates from Google or its maker. The certificates can name the phone or its batch by a number, say about how many certificates it was given
in the last 30 days, and whether it was reported lost. Datapavan does not show that part, but another program that reads
the codes could. The answer holds nothing about your apps, about what Datapavan found, or about how you use the phone.
Whoever has read the codes keeps what they say: it cannot be taken back. The key made for the answer is deleted at
once, and Datapavan keeps nothing of the check on that phone. **The phone that checks** holds the digits, the codes and
the result in memory while the page is open. Where Android closes Datapavan meanwhile, as it can while the camera app is
open, Android itself keeps them for the page until you come back or leave it; with "Keep nothing on this phone" they are
gone. A photo of a code that the phone's camera app takes for Datapavan is deleted as soon as it is read, also when it
holds no code or you cancel. A picture you pick from your gallery stays there, and so does any copy that your camera app
keeps; both can reach a cloud, with the other phone's certificates in them. On some phones Android has to fetch a key
from Google before the phone can answer; Android does that itself, over its own connection, as for the hardware check.

Datapavan Basic can read the codes with the camera itself, if you allow it. No picture is kept or sent. If you do not allow it, or take the
permission back, Android also keeps Datapavan Basic from opening your camera app. You can then photograph the codes
yourself and choose the pictures. Such pictures stay in your gallery until you delete them.

**If you let another phone recognise this one** (from the release after 0.3.0), this phone's secure hardware makes a key for that one phone
and keeps it. Five digits that stand for the two phones are in the key's name, and Android keeps the day on which it was
made. Datapavan writes nothing else down: no name, and no list of checks. It shows how many phones can recognise this
one, by the last two digits of each (more where two end the same), and not whose they are. Only the phone that asks is
told: it sees whether you let it. The key is made only after you tap "Let it recognise this phone"; if you go back before
the codes are shown, nothing is kept. You can forget each one, or all, under "Phones that can recognise this one". At its
next check, that phone then says that it does not recognise yours.

**If you have this phone remember another one** (Datapavan Basic, from the release after 0.3.0), it keeps what that phone's hardware said at the
check, its model where the hardware confirmed it, the public half of its key, the numbers of its certificates, the same
five digits, two days, and a name if you type one. The two days are the one on which you had it remembered, or
remembered anew, and the one of the check that the rest is of. It keeps no list of checks: also not that one of them
found a change which you did not accept. The keyboard is asked not to learn the name. All of it is in one file, encrypted
under a key that Android's keystore keeps, and is never backed up or moved to another phone. It is written only after you
tap "Remember this phone". Whoever opens Datapavan on this phone can see it, and so learns whose phone you checked, and
when. The file opens only while the phone is unlocked, but not on Android 12 to 14: there someone who can run code as
Datapavan can open it on the locked phone too.

With "Keep nothing on this phone" no other phone can recognise this one, and this phone remembers another one only until
its screen turns off. The page with the digits, which two people may look at, is the same with that setting on and off.
Whoever asks to be let learns on the next page that it is not possible on this phone; the setting is named only after a
tap on "Why?". Turning it on deletes what was remembered and the keys, and so does "Delete everything now".

**Datapavan Advanced, from 0.2.0, also keeps:**

- **A connection log, only if you choose to keep one.** You choose none, 1, 7 or 30 days; until you choose, it
  keeps nothing. Each record holds the app, where it connected (the address, the port and the name, with where
  Datapavan learned the name), the bytes each way, the time, and whether you were using the app then, it ran with
  its notification, or neither. Each record is encrypted under a key for its day that Android's keystore protects;
  on a phone with a screen lock, earlier days can be read only while it is unlocked. Days past your choice are
  deleted with their keys, and one tap deletes everything. For apps you send through your circumvention tool, the
  log keeps no destination unless you turn that on. For the connections of a circumvention tool, such as to its
  servers or bridges, it keeps the time, the bytes and the app, and where the tool connected only while "Log where apps
  connect through your tool, WireGuard or a proxy" is on, or for a tool you chose to log. Then where the tool connects
  for itself is logged from then on, until you turn that off, but not where it connects for the apps you send through
  it, as far as Datapavan can tell: a connection to an address Datapavan asked the tool for, or to a name Datapavan's
  lookups or the connection itself gave for what it asked, in the ten seconds after it asked. What it cannot tell apart
  is logged as the tool's own: a connection that names nothing Datapavan can read, one opened later than that, and what
  an app that uses the tool's proxy on the phone sends through it, which Datapavan cannot see. A connection of a tool
  whose names match a known tracker is kept in full. A tool counts here if Datapavan knows it by its signing key and it
  can run beside Datapavan's VPN (in its proxy mode, or Tor Browser and Briar, which carry Tor inside), and so does the
  tool you send apps through. While Datapavan does not count a tool you chose as one, your choice waits, and its
  connections are kept as any app's. When an app uses a proxy of its own, the record keeps by
  default that the app used a proxy, which kind, when, the facts that name no address (such as whether a password
  was sent unencrypted, whether it is the proxy in Android's settings, whether it is on your local network, and
  whether Datapavan could not tell it was a messenger's proxy), and which known trackers its
  connection's names matched (by their εxodus ids, which name a tracker's company, not a destination). Only while
  "Log where apps connect through your tool, WireGuard or a proxy" is on, or for an app whose proxy you chose to log,
  does it also keep where the proxy is (its address and the name a DNS answer gave it), what the app asked it for
  and, for a messenger's proxy, the name its connection sent in place of its destination. If you choose to log where
  one app connects through a proxy, its proxy's address and where it asked to go are logged like any connection from
  then on, until you turn that off, but not for the proxy in Android's settings, a proxy on your local network,
  Android's PAC proxy or a circumvention tool that counts as one here. A proxy that a PAC file names, or the one in
  Android's settings when it is given by name, may be taken for the app's own and logged. What was logged before stays
  for the days you chose. It never keeps a proxy's password, which Datapavan reads past and
  does not store, and says only that one was sent unencrypted. The records of a connection taken for a messenger's
  proxy wait ten minutes in memory before they are written, so that one Datapavan corrects in that time is written
  correct. A request an app sends to the proxy in Android's settings, written as for a proxy, is kept as an app's own
  proxy is: its kind and the facts, not the proxy's address, while that switch is off. So is an app's UDP to its own
  SOCKS5 proxy's relay at that proxy's own address, while the connection on which the proxy took the app's `UDP
  ASSOCIATE` is open, for up to 16 such connections of an app at once; a relay at another address keeps its address. When tracker blocking refused a
  connection, its record says so, with the name of the tracker's software
  package (for example `com.google.firebase:firebase-analytics`), which names a tracker, never a destination, and
  is kept whatever the switch for your tool says. A connection Datapavan made through your network's own proxy (see
  "What Datapavan Advanced connects to") is kept as any direct one is, with where it connected and its name, and
  marked as having gone through that proxy. Its record never keeps the proxy's address, its answer, or why the proxy
  was used.
- **Each app's recent traffic, for the "Now" view,** in memory only. It is gone when the firewall stops. Where an
  app's own proxy is (its address, name and network, and for a messenger's proxy the name its connection sent) is
  shown there, in memory only, while the connection is open and for ten minutes after it ends, whatever "Log where
  apps connect through your tool, WireGuard or a proxy" says. So is where a circumvention tool connects, for itself or
  for the apps that use it, the apps you send through it among them: its servers, its bridges, and the places it
  reaches directly for those apps. Anyone who opens "Now" in that time can see them. Where the app asked the proxy to
  go is shown only while that switch is on, or for an app you chose to log that way. "Now" also shows the proxy set in
  Android's own settings, while one is set, and whether Datapavan sends apps through your network's own proxy. What
  Datapavan learns of that proxy, such as whether it now comes first or asked for a password, stays in memory only. To
  tell Telegram's, WhatsApp's and Signal's own connections from their proxies', it also notes in memory, until the
  firewall stops (and across the tunnel's own restarts, which hand it on): when each of them last connected to its
  maker's network, which counts for ten minutes; the names Telegram and WhatsApp looked up through Datapavan, as
  hashes that cannot be read back, each for an hour; and when Signal last reached a payment's or a debug log's server,
  which counts for ten minutes. Nothing of it is written anywhere. With tracker blocking on, it also counts in memory
  how many lookups and connections blocking stopped for each app and tracker, and since when. From 0.2.2, "Now" also
  keeps in memory when apps were without the VPN, for how long and why. From 0.3.0 it also asks Android how much each app
  sent and received over Wi-Fi and mobile data, when the VPN starts or stops, when you change which apps you leave out,
  and once a minute while "Now" is open and an app is left out. It compares that with what the VPN carried for each app,
  and so "Now" can say how much each app you left out sent and received while the VPN ran, and how much, at the least, all
  the other apps together did in a time without the VPN, naming none of them. Those sums, and what Android answered for them, are in
  memory only, and go at the latest when Datapavan's network part ends. And "Now" asks Android, for the apps it shows,
  whether each came with the phone and which app last installed or updated it; it keeps the answer in memory while the
  view is open. From 0.3.0 it also keeps in memory, for each app and place, how much was sent
  while the app was in the background and while its notification could show, so that "Now" can say how much went to each
  kind of destination, such as analytics or advertising trackers; and, for each second, how many packets each app sent and
  how many of them were small, so that "Now" can say that an app kept sending, for how long and how fast. It also counts,
  for each app and the last 15 minutes, how many places it had connections to, how often what arrived on one was followed
  at once by something leaving on another, and how many kinds of encrypted greeting were open at once: places and
  greetings only as codes made with a random key, and none of these counts is shown to anyone or written. If you keep a
  connection log for 7 days or more, an app's history sets the app's days beside each other in memory, and with 30 days it
  and "Now" mark some; what was read of earlier days goes when the screen goes off. And it keeps in memory, for each app and place, when small exchanges passed on the app's connections while it was not on your
  screen, with their sizes, and when each app was last on your screen, could show its notification or ran a service, so
  that "Now" can say that an app kept a connection open, for how long, until when and at what rhythm. For apps whose
  destinations are left out, it does so for each connection, with no place; for a circumvention tool, never. What ended
  while the screen was off stays until the screen next goes off. On Android 10 alone, it also keeps in memory when Android last
  told of a change to four kinds of another app's access that it lets no app read there (display over other apps, usage access,
  installing unknown apps, and starting a VPN), until you looked at Android's page or the VPN stops. Nothing of it is written anywhere.
  From the release after 0.3.0 it also keeps in memory, for ten minutes, or until the phone next wakes, which places each app tried without an
  answer, or was refused by Datapavan itself: the name or address, whether it is on your own network, by which way the app went (directly, through
  your tool or through a WireGuard configuration), and the minute, whatever your connection log keeps. By that and by what "Now" holds, an app's
  page can say under "This app does not work" whether data came back for the app; it names no place there. It is never written anywhere, and goes
  when the VPN stops and, with "Keep nothing on this phone", when the screen turns off.
- **The sensor log** (from 0.3.0): when the microphone or a camera was in use, from what Android tells every app without
  naming the app; the audio source, whether Android gave the recording silence, whether a call was up, whether the
  screen was on and the phone locked, and the apps that may have recorded, inferred from what was on screen and which
  services ran (or the app Android's record names, with the grant above). On Android 10 and 11, Android also tells
  Datapavan Advanced when a phone call rings, runs or ends, recording or not, never the number. In memory for the "Now"
  view, for 24 hours; there a use that one of your phone's own calls began or ended keeps that time for one hour after
  the call. If you keep a connection log, also in it, encrypted as its records are, for the days you chose: each use of
  the microphone or a camera with its times and apps, a call through an app such as WhatsApp among them. A use that
  touches one of your phone's own calls (through your mobile carrier, Wi-Fi Calling included) has no time there. One
  record for each day says only how many such uses ran during calls and for how many minutes, which apps may have
  recorded, with their minutes in coarse steps, and what was still in use as the day ended; and of each of these apps,
  whether it had an accessibility service on, was the phone's assistant or was the keyboard. Where Android's record had one
  app for such a use, with the grant above, it is that app alone. A day on which Datapavan's
  VPN ran for less than six hours has no such record; after a crash the count begins anew, and what came before it is in no
  such record; and with a log of one day there is none at all. So the sensor log
  does not show when you had a phone call; only an app that records in pieces, with pauses between them, can leave a gap
  where one was. The rest of the connection log can show it: it keeps when each app connected, and your phone app or
  Google Play services may connect as you call or are called; and an app in a day's record that was open only once that
  day can show it too, by when it connected. With "Keep nothing on this phone", only this screen-on session's, in
  memory, and nothing while the screen is off.
- **A baseline for each app, only if you turn it on** (off until you do; never with "Keep nothing on this phone"): at
  most ten numbers for each app, the most it sent in one day in the background, in all and to each kind of destination,
  for the last 30 days or so and as many again for the 30 before. For today, until the day ends, ten more for what it sent
  in the background, and ten for what it may have sent there: while Datapavan could not tell whether you were using it, or
  to a place that no connection named. No time of day and no destination, only the dates those stretches began, how many
  days were counted, how many of today's hours count, up to six, and since when each kind of destination is counted, where
  the tracker list changed; and, for an app that came back into the firewall, had a tracker blocked, or whose destinations
  were not kept, how many of the next seven counted days are left. The older 30 days go when the
  newer are over, and "Start again" deletes everything. It is encrypted under a key that opens only while the phone is
  unlocked, so that "Now" can say when an app sent more than on the days before.
- **The home-screen widget, only if you put one there** (from 0.3.0; never with "Keep nothing on this phone"): Datapavan keeps
  nothing for it, but your home screen is another app and gets what the widget shows, as does whoever looks at the phone:
  whether Datapavan's VPN is on, how many apps you were not using sent data, and how much. It names no app.
- **The days with a mark, only if you let the notice count marks** (from 0.3.0, off until you do; never with "Keep nothing on
  this phone"): for 28 days, on which days an app was marked for sending far more than before, so that the notice can leave
  that app out, or stop counting marks. A day older than that is deleted while the VPN is off too: about every six hours if
  you keep a connection log and the phone was not restarted since, else when Datapavan's network part next starts. On a locked phone, which cannot open the file,
  it is deleted whole 28 days after the last day was written into it. It is encrypted as the baseline is, and deleting the
  log deletes it too.
- **For comparing an app's days, in the connection log** (from 0.3.0, only if you keep it for 7 days or more): for each
  day that is over, each app's sums of that day by kind of destination, with what may have gone to each, and which trackers were
  blocked in it, made from
  its records and gone with them. If you keep the log for 30 days, it also holds how many whole hours of a day Datapavan's
  VPN ran and could tell which app was in use, not which hours, and that an app came back into the firewall on that day.
  All of it is encrypted as the records are, and goes with its day.
- **Your circumvention tool's settings:** whether apps go through it and which ones, the tool's host and port, and
  the user name and password Datapavan made for it, which are encrypted under a key that Android's keystore protects.
  Since 0.2.0 the user name is 12 random letters and digits made with the password, so that your tool's own settings,
  where you type both, do not name Datapavan; a password made before keeps the name `datapavan`.
- **"Send apps through this proxy", if you turn it on** (off until you do): for each network's proxy you chose, the
  kind of network (such as Wi-Fi or mobile) and the proxy's host and port, never the network's name, until you turn
  it off, or until Datapavan has not seen that proxy in a network's settings for 90 days.
- **The apps you leave out of the firewall,** which then go to the internet without it: their names, until you take
  them back. A left-out app's requests through Android's PAC proxy, if a PAC file is set, come back into the firewall
  under that proxy's own name, and are shown and recorded there.
- **Tracker blocking's settings, if you turn it on** (off until you do): whether it is on, whether it includes
  browsers and your tool's own lookups, when a pause ends, and the apps and trackers you allowed, by the app's package
  name and the tracker's host, with when each allowance ends. To tell, for a few hosts that serve both tracking and an
  app's own sign-in, which one an app uses, it reads the tracker scan's results already kept on the phone. With "Keep
  nothing on this phone", these settings stay behind Datapavan Advanced's own code, and nothing of blocking is
  recorded. A wipe deletes them, or, while the VPN runs, once it stops. The scan's results are then not kept on the
  phone, so the firewall keeps its own copy of them in memory, for the apps installed now, never written anywhere,
  until the VPN stops; until your apps have been checked, the trackers it blocks only in apps whose code was checked
  are not blocked, and its section says so.
- **Which apps you gave less internet** (from the release after 0.3.0): each app's name with your choice, "Internet only while you use
  it", "No internet", "Not on mobile data" or "Not on Wi-Fi", and when an hour that you allowed ends. They are encrypted,
  as tracker blocking's settings are, and stay for an app that you remove, so that the choice holds if it is installed
  again. To know whether you are using an app, Datapavan reads Android's record of the apps on your screen at the moment
  that such an app connects, and keeps nothing of the answer. How often it refused an app is counted in memory alone, and
  goes at the latest when the VPN stops.
- **What new apps may do, only if you set it** (from the release after 0.3.0): your choice for apps installed from now on; and, while it is
  not "Internet allowed", a list of the apps on this phone that can use the internet, with the time at which each was
  installed, by which Datapavan knows a new one, and the names of the new ones that you have not looked at yet. Both are
  encrypted in the same way. The list goes when you turn the setting off. The notification that a new app tried to
  connect does not name it. With "Keep nothing on this phone" your choices for apps stay, as tracker blocking's settings
  do, and the list and the new names are in memory alone.
- **A letter to an app's maker** (from the release after 0.3.0): if you ask for it, Datapavan writes a letter that asks the maker which data
  about you the app sent, and to whom. It names the app and the companies' services that Datapavan saw it contact, from
  your connection log and from what "Now" holds. It has no time, no address of a server and nothing that identifies you.
  Datapavan sends nothing: you copy the letter or open your mail app with it, and that app keeps its own copy. Datapavan
  keeps neither the letter nor a list of whom you wrote to. A button opens the app's page in your store. With "Keep
  nothing on this phone" there is no such letter.
- **The last seven days** (from the release after 0.3.0): a page that sums up what your connection log already holds. It is made when you
  open it, and nothing new is kept for it.
- **Datapavan Advanced's own code, if you set one** (needed with "Keep nothing on this phone"): never the code itself,
  only a value that checks it, made with a key that the phone's secure hardware keeps, and the count of wrong tries
  and how long Advanced locks after you leave it.
- **The apps whose proxies you chose to log, and the circumvention tools whose own connections you chose to log, if
  you choose any:** each one's package name and when it was first installed, never anything of its connections, so
  that an app installed again, or another app that Android comes to count with it, is not logged on your earlier
  choice. A tool's choice is kept while Datapavan does not count it as a tool, and acts again once it does. Datapavan
  Advanced lists them behind its own code, each with a way to stop it. With "Keep nothing on this phone", they are
  kept in memory only, go when the screen turns off, and go with a wipe; and nothing of them is logged, since the
  log keeps nothing: they only change what "Now" shows until then.
- **Datapavan Advanced's onboarding and set-up checklist:** which of onboarding's steps you went through, and whether
  you chose the summary notification, and from 0.3.0 its line on the microphone and the cameras, the notice of their
  uses, and whether that notice counts marks too, each off until you turn it on; and, as Datapavan's VPN last read them while it ran, whether Android's always-on
  VPN and its blocking of connections without a VPN were on, the phone's count of restarts at that run (to say that
  the VPN stays off after a restart), whether Android last ended it for another VPN app or from its settings (so that
  the tile asks before it starts it again), how many times in a row it came back by itself after its process ended,
  the smallest packet size a network allowed in each of its latest two runs, with nothing that names a network,
  whether Android took Datapavan's request to start the VPN again if it stops, and whether the two Quick Settings
  tiles are added. On Android 10 also how many times Android was asked, since it last started, which app a connection
  belongs to, how many times that is in a day, from when until when Datapavan counted, for how long nobody did, when
  the phone started, what you were told of it, and whether the phone's own code has the error behind it, with the
  version of the system in which that was read. This shows when the VPN last ran. Nothing about any app. The summary
  notification, if you chose it, is worked out on the phone from what "Now" holds in memory, says only how many apps
  sent how much, or how much was sent with no app's name, and Datapavan keeps it nowhere; where Android's notification
  history is on, Android keeps it there for 24 hours, as it keeps every notification. From 0.3.0, if you turn that on, it
  also says for five minutes after you unlock the phone up to how long the microphone and the cameras were in use while the
  screen was off; and a notice, if you turn it on, says how many such uses there are to look at, in one number with the apps
  that have a mark, if you let it count those too. The uses come from the sensor log in memory. Neither names an app or says anything of your phone calls: a use that began or ended in a call, or close to one, is not in
  them then: the notice counts it only hours later, the summary only if it began in the call and still runs hours later, and
  neither counts one that both began and ended in calls. Whoever unlocks the phone can read them, and so can the apps you let
  read your notifications. With "Keep nothing on this phone" there is neither.
- **How those settings are kept:** your circumvention tool's settings, "Send apps through this proxy", the apps you
  leave out, tracker blocking's settings, the apps and tools you chose to log, how apps that go directly look up
  names, and the VPN's own state from the bullet above (Android's VPN settings as it last read them, the restart it ran
  in, whether another VPN or you took its place, its counts and the tiles added; onboarding's steps and the summary's
  choice stay in a plain file of their own, which says nothing about any app) are kept together in one file, encrypted under the key that also keeps which apps go through each WireGuard
  configuration: Android's keystore keeps it, it opens even while the phone is locked, and the file is never backed
  up or moved to another phone. A copy of the phone's files shows nothing of them unless whoever made it can run code
  as Datapavan Advanced on that phone. If that key is ever lost, as after the phone's key store is reset, these
  settings go: Datapavan holds every app, and says so in one notification that names nothing, until you choose on
  its screen.
- **The WireGuard configurations you add,** at most eight: each one's text, which holds its private key and its
  server, and the name you gave it, encrypted under a key that Android's keystore keeps (in the phone's separate
  security chip where it has one), in storage that is never backed up or moved to another phone. Beside them, also
  encrypted, under a key that opens even while the phone is locked: which apps go through each, which one is the
  default, and whether its apps reach your local network directly. With "Keep nothing on this phone", the configurations
  go under a second key, which opens only while the phone is unlocked: if Datapavan
  starts again while the phone is locked, their apps wait until you unlock it, and one notification, naming no
  configuration, says so. Removing a configuration deletes its text and name; if you chose that its apps wait, their names stay
  until you give them another way. A photo of a QR code that the phone's camera takes for Datapavan is deleted as
  soon as it is read, also when it holds no code or you cancel; a picture you pick from your gallery stays there,
  and Datapavan says that it holds the configuration's key.
- **A configuration's file that you choose,** on Android's own screen for files: Datapavan Advanced reads its name and its
  text, at most 16 kilobytes, and no other file or folder. The file stays where it was, and it holds the private key for
  anyone who can read it. From the release after 0.3.0 on, Datapavan can delete it for you, once the configuration's server
  answered for the first time: only that one file, and only after you tapped the button and said yes. Until then it
  remembers, in memory alone, where the file is, its name and a SHA-256 checksum of it. Just before the deletion it reads
  the file once more, and leaves it alone if it has changed. It forgets all of this when you close the page, and asks
  Android for no lasting access to the file. The button is there only if Android says that the file lies in the phone's own
  storage, and you picked it from Downloads or from the phone's folders; not for a file on a memory card or a USB stick, in
  a cloud folder, or in another app's own place. If an app keeps the file's folder the same on your other devices, the file
  may be deleted there too.

## Datapavan Basic cannot open network connections

Datapavan Basic, at every version, does not request the INTERNET permission, so Android itself prevents it from
opening network connections. The build fails if any component tries to add that permission. Like any
app, it can still hand information to another app when you ask it to, for example when you open a link.

What Android itself does is outside Datapavan's control. On phones with Google's services, Play Protect may give Google information about the apps you install from any source, Datapavan included, and may send it an unknown app to check. You can turn part of this off in Play Protect's settings in the Play Store. Datapavan's hardware check can also make Android contact Google: on phones that get their attestation keys from Google's provisioning server, a check that finds none left asks Android for more (Android 13 tells the provisioning service, and from Android 14 the keystore asks it), and Android fetches them over its own connection. Datapavan sends nothing itself.

## What Datapavan Advanced connects to

Datapavan Advanced, from 0.2.0, passes your apps' traffic on to where they send it, through the firewall on the phone;
none of it goes to us. Of its own, it looks up the names that apps which go directly ask for. By default it uses
Oblivious DoH: each question is encrypted on the phone for a resolver (the "target"), and sent through a relay run by
another operator in another country. The relay sees your address but not the question; the target sees the question
but not your address. The default relays and targets are Numa's relay in Germany with Cloudflare's target in the
United States, and crypto.sx's relay on Fastly with dnscry.pt's target in Germany; you can see and change them in
Datapavan Advanced. When the first pair is slow to answer, Datapavan asks the second too, so both targets may see that
name. When neither pair answers, the question goes the same way through your circumvention tool, if one is on: the
tool cannot read it. When that does not answer either, or no tool is on, Datapavan asks other resolvers directly,
encrypted: first the targets' own operators (Cloudflare and dnscry.pt by default), then the resolvers on its list
that filter nothing. Each of these sees your address and the names. "Strict" does not prevent this; the network screen
names the resolver while it lasts. Instead, you can choose an encrypted resolver from a list, each with its operator,
country, what it says it logs and what it blocks, or give your own, which Datapavan tests with one question before it
keeps it; that resolver then sees your address and the names. When the resolver you chose does not answer, Datapavan
uses Oblivious DoH and then the others, unless you turned on "Only this resolver". When none of these answers on your
network, Datapavan uses your network's DNS resolver, which can see the names; Datapavan says so while it lasts. It
also uses it for about nine seconds at a start or after a change of network, if the network blocks the relays while
your tool is on without a connection. With "Strict" on it never uses it. Names of your own network (a printer, a
router) always go to your network's resolver, and a name under your network's own domain goes there only when the
internet does not know it. Datapavan keeps no list of the names apps look up, apart from the connection log, if you
keep one; it keeps answers in memory for up to a day. Resolvers change their keys about daily, so when Datapavan
starts, it first fetches the first resolver's current key. That resolver then sees your address, but no question, and
could guess that the names a relay brings moments later are yours. It sees your circumvention tool's address instead,
if the tool is on and brings the key within a second. The first names wait for the key, and go on to the next
encrypted way after 3.4 seconds at most. Other keys, and keys changed since, are fetched minutes later, or at once
where names need them. When a resolver takes longer than a second to answer, Datapavan also asks it, by the same way,
for the list of the internet's root servers, to learn whether that way still works. That question is the same on every
phone and holds no name that your apps looked up.

From 0.3.0, you can turn on "Only Oblivious DoH". While it is on, a name that Datapavan looks up goes by Oblivious DoH,
directly or through your tool, or gets no answer: it asks none of the other resolvers above, nor your network's, except
for names of the network you are on. That holds for the names of your tool's and your WireGuard servers too, and on
Android 10 for every app's lookups, also those of the apps in a WireGuard configuration. On an Android 10 that Datapavan
can no longer ask which app a connection belongs to, or soon cannot, it does not hold with a tool on: the tool's own
lookups go to your network's resolver, and later those of all apps through your tool, as said below. While it is on, Datapavan does not look up the name of a
proxy that Android's settings set for the whole phone. The target could still guess, as said above. If you
tap "Use other encrypted ways for one hour", names go to those other resolvers again, encrypted, and each sees your
address and the names; that ends after an hour, or sooner once Oblivious DoH answers or the network changes, and a
notification says so meanwhile, but not with "Keep nothing on this phone", with which it also ends when the screen turns
off. Some lookups never pass Datapavan, with this switch or without it: those of apps you left out, of apps that ask a DNS
server of their own, and Android's own check of the network; and with Android's Private DNS set to a provider, every app's
names go to that provider, whose own name Android looks up through Datapavan.

With that switch on and Private DNS set to a provider, while names get no answer, Datapavan asks through a relay once a
minute for the list of the internet's root servers, as told above, as long as the screen is on, so that names come back
soon after the relays do. If the resolver's key is missing, it fetches that first.

When you send apps through your circumvention tool, their lookups go to the tool, and their other DNS questions go
through the tool by the same encrypted ways, so the resolver sees the tool's address, not yours. Android 10 does not
say which app a lookup is for, so every app's lookups go by Datapavan's encrypted way, and through your tool when it
does not answer. Only your tool's own server names may go to the network unencrypted, when nothing else answers. On an
Android 10 that Datapavan can no longer ask which app a connection belongs to, every app's new connections go through
your tool until the phone restarts, and the tool's own lookups go to your network's resolver. They go there from some
time before that, once Datapavan has taken the tool out of its VPN to be ready. If a WireGuard
configuration is in use too, or Android blocks connections without a VPN, the apps in Datapavan's VPN have no
connection until that restart. Apps you left out of it still go directly, unless Android blocks that. Datapavan says so
before.

Where the network you are on names a proxy in its own settings (a Wi-Fi network's, or a mobile network's APN proxy)
and an app that goes directly cannot connect directly, Datapavan Advanced connects it through that proxy, as Android
would for apps without Datapavan. That proxy is a setting saved on this phone for that network, set by you, by
whoever manages the phone, or by someone who had it, and it may be a service outside your network. Datapavan asks it
to connect to the address and port the app asked for (an HTTP `CONNECT`), with no `User-Agent` or other header that
names Datapavan or the app, and never with a password. Only once the proxy refuses an address, without asking for a
password, does Datapavan ask it by a name, and only by the name Datapavan's resolver gave that app for that address,
never one whose DNS answer carried Encrypted Client Hello (ECH), which is meant to keep the name hidden; once that
works, it asks that proxy by name first. Many proxies refuse that request for every port but 443 (HTTPS). Where the
proxy refused it for a port, and only then, Datapavan passes an app's plain HTTP requests on that port to the proxy in
the form proxies take, with the site's name (or, for a request that names none, the address the app connected to)
written into each request's first line, as Android's own HTTP clients send them through a proxy without Datapavan;
nothing else the app wrote changes but the field that says a body comes in chunks, written in lower case. To do so it
reads each request's first line and fields in memory, and keeps only the site's name, which its resolver had given
that address, while the connection lasts and in the connection log, if you keep one: never the page's address within
the site (its path or query). It does this only for a request that names a site Datapavan's resolver gave that app for
that address, or names none, never for one that carries a password for the proxy or opens a WebSocket, and never for a
site tracker blocking stops; the later requests of that connection must name the same site. It remembers a port, in
memory only and for that proxy, only when the proxy refused it for at least two different sites within ten minutes,
and then for ten minutes at a time, so that later connections there go this way at once; it forgets the port as soon
as the proxy opens a tunnel to it, and never learns one from a single site's refusal or from encrypted (HTTPS)
connections. The proxy then sees
where those apps connect, the names of most sites they open and what they send unencrypted, as a network would, and it
may tell those sites the phone's address on the network you are on, as it would without Datapavan. It never gets an app's UDP, nothing of an app you send
through your circumvention tool, nothing that goes through a WireGuard configuration, no connection to an address on
the network you are on itself (such as your router or printer), nothing to an address its settings exclude, and
nothing to a name they exclude when the app looked that name up through Datapavan. A circumvention tool's own
connections may go through it by address, never by name. A proxy on the phone itself is never used: it is usually a
tool's local port, and "Now" says so. On Android 17, a proxy on your local network is used even while you have not
allowed Datapavan to reach your local network, since Android let Datapavan reach such a proxy when this was tested;
"Now" then suggests allowing it, in case apps cannot connect. If you set this proxy up as your own privacy proxy, the switch "Send apps through this
proxy" under it in "Now" sends the TCP connections of every app that goes directly through it, within the same
limits, not only where a direct connection fails. While it is on, no such connection goes directly: each time the
phone joins the network, a new connection waits, for up to 3 seconds, until Datapavan has read the proxy's address,
and then goes through it; when no address of it can be used, or none came in that time, the connection fails, and
"Now" says so, with the switch there to turn off. Your circumvention tool's own connections, and an app's that goes
through a WireGuard configuration, do not wait. Datapavan's own lookups use the same proxy in their own way:
directly first, and through it, by the server's address, only when they cannot connect directly.

When you add a WireGuard configuration of your VPN provider, Datapavan Advanced connects to that provider's server,
the one the configuration names, for the apps you send through it; their lookups go to the configuration's DNS server
through it. While any app goes through a configuration, every app's ping, and traffic Android names no app for, also
go through your default configuration, which Datapavan says, and wait while it cannot be opened. That holds for your
local network too. Only what is sent there over UDP goes directly, while you let that configuration's apps reach it
directly; on Android 17 it goes nowhere. Android 10 does not say which app a lookup is for, so there every app's
lookups go to your default configuration's DNS server (unless "Only Oblivious DoH" is on), and that server sees the names,
also those that apps you send through a circumvention tool look up. While that server does not answer, the lookups go
by Datapavan's encrypted ways. Where the configuration names its server by a host name, Datapavan looks it up by the
same encrypted ways; only when none answers, and "Strict" and "Only Oblivious DoH" are off, does your network's
resolver, which can then see which provider you use, and Datapavan says so. Datapavan Advanced reads a QR code
without the camera permission: the phone's own camera app takes the photo for it, or you pick a picture.

## Permissions and why they are needed

| Permission | Used for | From |
|---|---|---|
| See installed apps | Listing apps and their permissions | v0.1 |
| Usage access (granted by you in Settings; optional) | Showing how much data each app has sent and received, and which apps you have not opened for a long time. For this, Datapavan reads only totals and the date each app was last used, and keeps none of it; Datapavan Basic never reads which app you opened when. When you check one activity in an app, it also reads the phone's total traffic counters, which need no permission, to see whether Android's count is up to date; these numbers stay in memory while the check is on screen | v0.1 |
| Usage access, in Datapavan Advanced | Telling, for each connection, whether you were using its app at that moment, it ran with a notification Android showed (music, navigation), or neither. For this, Advanced also reads Android's record, back to the phone's start, of which app was on screen and when, which apps ran a foreground service, which ones you used in other ways (as by tapping their notification), and when the screen turned on or off and the lock screen showed; and whether each app may show notifications. It keeps what it learns in memory for the "Now" view, and, if you keep a connection log, as the state of each record, for the days you chose; and from 0.3.0, only if you turn them on, in the sums of the baseline and the days with a mark. From 0.3.0 it also serves the sensor log, which keeps in memory and in that log which apps may have used the microphone or a camera; and by it Advanced reads how much each app sent and received by Android's own count, for what "Now" says of traffic outside the VPN, in memory only | Datapavan Advanced, from 0.2.0 |
| Network state | Telling whether a VPN is active. It does not allow any connection | v0.1 |
| Hide other apps' overlays | From Android 12: while Datapavan is on the screen, other apps cannot draw over it. It does not allow any connection | Datapavan Basic after 0.1.2, and Datapavan Advanced |
| Detect screenshots and screen recording | From Android 14, Android tells Datapavan when a screenshot is taken of its screen, and from Android 15 when its screen is being recorded, so that Datapavan can say so. Datapavan never gets the picture or the recording, and keeps only a count in memory while it runs. Android's screenshot preview then says that Datapavan detected the screenshot. It does not allow any connection | Both editions, from 0.2.0 |
| VPN (granted by you) | The **local** firewall. Traffic is filtered on the phone and never sent to us | Datapavan Advanced, from 0.2.0 |
| Internet | Forwarding the traffic of other apps through the local firewall. Datapavan Basic never asks for it | Datapavan Advanced, from 0.2.0 |
| Notifications (granted by you, from Android 13) | Two notices about the WireGuard configurations: when one kept under "Keep nothing on this phone" waits for you to unlock the phone, and when Datapavan can no longer open what it kept and holds your apps until you choose. One when Datapavan can no longer open its own settings, as after the phone's key store is reset, and holds your apps until you choose. From 0.2.2: one when Datapavan's VPN stopped without you turning it off; one when Android cut Datapavan off from the network, until the phone restarts; and on Android 10, one when the phone needs a restart before Datapavan stops asking Android which app a connection belongs to, and one when it has stopped. If you turn it on, one while the names of apps that go directly go to your network's resolver, since no encrypted way answers. From 0.3.0, with "Only Oblivious DoH": one while names get no answer, if you leave it on, and one while you have paused that switch, until when. If you choose it, and only without "Keep nothing on this phone", the summary: how many apps you were not using sent data in the last 10 minutes, and how much, or how much was sent with no app's name (from 0.3.0, if you turn that on too, also up to how long the microphone and the cameras were in use while the screen was off, naming no app and with nothing of your phone calls), hidden on the lock screen and not sent to a paired Wear OS watch. From 0.3.0, if you turn it on, and only without "Keep nothing on this phone", a notice of how many uses of the microphone and the cameras while the screen was off there are to look at, and, if you turn that on too, how many apps have a mark, in the same number, hidden and kept from a watch in the same way. None of them names an app, a provider or a configuration | Datapavan Advanced, from 0.2.0 |
| Local network (granted by you, from Android 17, which lists it under "Nearby devices") | From Android 17, Android checks the traffic that apps send to your local network (a printer, a TV, the router's page) as Datapavan Advanced's, since it leaves the phone through Datapavan's VPN. With this permission, Datapavan passes that traffic on for the apps that hold the permission themselves, and refuses it for the others, as Android would. Datapavan asks for it during set-up and in "Now" | Datapavan Advanced, from 0.2.0 |
| Android's record of app operations (`GET_APP_OPS_STATS`; granted by you over USB, from a computer, never in the app) | Reading each app's last use of the microphone and cameras, and when Android last recorded it reading the clipboard (on Android 10, asking for it) or being told that it changed (never what the clipboard held), from Android's own record, one kind of use at a time. Whoever holds this permission could read every app's last use of every kind of access, such as location, contacts, SMS or the call log, and, on Android 11 to 16, an app built for that purpose could also read Android's history of that use; Datapavan is not built to read that history and reads only the last use of the microphone, the cameras and the clipboard. It does nothing until you grant it and agree in the app, and you can take it back with a computer, as the app's guide shows, or by uninstalling | Both editions from 0.3.0, from GitHub, F-Droid and Obtainium; not Datapavan Basic from Google Play |
| Change network state | On Android 10 and 11 only: following the network beneath the VPN (Wi-Fi or mobile data) as it changes, since Datapavan's own connections run inside its own VPN. From Android 12 it is not requested | Datapavan Advanced, from 0.2.0 |
| Camera (granted by you, when you tap "Scan") | Reading the square codes of another phone in a check from a second phone. Datapavan uses the camera only while that page is open and in front, and keeps no picture: each one goes to a separate process of Datapavan's on this phone, which has no permissions and no network, is looked at there for a code, and is then overwritten. Datapavan works without it: you can choose pictures in its place. From Android 13 on, Datapavan gives the permission back after "Done" under the result, and as you leave the app with no check open; Android takes it soon after you leave Datapavan. If you leave in the middle of a check, or at the result of a phone that is remembered or could be, that happens the next time you open Datapavan and leave it again. On Android 10 to 12 it stays until you take it back in Android's settings. Android itself notes that Datapavan used the camera, and from Android 12 on shows that in its settings for a while. Datapavan Basic installs on phones without a camera too | Datapavan Basic, from the release after 0.3.0; never Datapavan Advanced |

## Optional updates of tracker lists (planned)

Datapavan itself only imports signed list files. If optional downloads come, they will be fetched
from a public mirror, and only if you turn this on. Like any download:

- the mirror's operator sees your IP address and the time of the request;
- the operator, and anyone observing your network, can tell that the device uses Datapavan.

The request contains nothing about your phone, your apps or your activity. Updates are signed, and older
lists are never accepted in place of newer ones. You can turn updates off and import list files
manually. Once mirrors exist, this policy will name each operator, and say what it logs and for how long.

## Contact

Questions about this policy: open an issue on GitHub. For anything sensitive, use the private
reporting form named in [SECURITY.md](SECURITY.md).

**If you write to the project,** it has your address and what you wrote. The mail lies on the project's own server and on the
maintainer's computer. The maintainer reads it, and may use an AI service to help with it. It is deleted once the matter is closed,
after a year at the latest, or as soon as you ask. If the project makes something public of it, it is the mistake and never who told
of it.
