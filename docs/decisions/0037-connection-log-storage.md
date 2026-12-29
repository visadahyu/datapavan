# 0037. The connection log: records sealed one by one, a key for each day, readable only on an unlocked phone

- Status: Accepted (by the maintainer on 2026-11-09; the rules of decisions 2, 3 and 6 found while building it, on 2026-11-10)
- Date: 2026-11-09
- Amended on 2026-12-15 by [ADR 0060](0060-sensor-log-and-the-usb-grant.md), accepted by the maintainer that day:
  decision 7, a second kind of record, the sensor log's; and on 2026-12-23, by the same ADR's amendment of that day: a day's
  one record for all of it that has no time; and on 2026-12-25, by its amendment of that day: three reasons in that record;
  and on 2026-12-23 too, by [ADR 0061](0061-traffic-shapes-and-the-destination-split.md)'s amendment, by the maintainer: decision 1, a mark
  for each day that counts for the flags.
- Amended on 2026-12-28, by the maintainer: decisions 1 and 2, the sums of the days that are over, sealed under a key of their own and opened
  together by one use of the private key.
- Amended on 2026-12-29, by the maintainer: decision 3, a shorter retention asks before it deletes days.

## Context

W4 stores every flow Advanced's network part sees: the app's UID, the name and where it came from, IP and port, protocol,
organisation, bytes each way, start and end time ([DESIGN.md §13.2](../DESIGN.md#132-v020-datapavan-advanced-the-connection-log-next-to-circumvention-tools)).
DESIGN.md §6.4 and VPN.md ask for app-private, encrypted SQLite with its key in the Android Keystore,
retention of none, 1, 7 or 30 days, and a one-tap wipe. The threat that matters most is a phone check at a
border or checkpoint (§8): there the log is evidence. Backups are already off (`allowBackup="false"` and
`data_extraction_rules`), and Android's file-based encryption protects the files of a phone that was not
unlocked since it started.

What the field does:

- **Tools of the same kind** keep their logs in plain app-private SQLite (NetGuard, RethinkDNS) or in memory
  and user exports (PCAPdroid).
- **Signal**, the usual reference for an encrypted local store, uses SQLCipher with one database key, kept
  wrapped by a Keystore key.
- **Two gaps remain even there.** First, deleted rows survive in flash memory, which no app can erase
  reliably (wear levelling); with one key for the whole database, anyone who later gets that key can read
  them. The known answer is crypto-shredding: destroy the key, not the data. Second, a key the app may use
  at any time can also be used by anyone who can act as the app, on a locked phone too.

Options:

1. **SQLCipher, one key** (net.zetetic:sqlcipher-android 4.20.0, BSD-style with attribution, OpenSSL inside):
   the whole file is encrypted, counts included. It adds about 3 MB to Advanced's APK for three ABIs (the AAR
   is 4.05 MB for four), C code with its own security updates, a new Maven source, and it shares both gaps
   above.
2. **SQLCipher, one database per day**, each with its own key wrapped as in option 3: both gaps closed and
   the counts hidden, at the same size and dependency cost as option 1.
3. **Android's own SQLite, each record sealed on its own** with AES-256-GCM (`javax.crypto`, Conscrypt, in
   every Android), with a fresh key for each day. Each day key is stored only wrapped by an RSA key pair in
   the Keystore whose private key works only while the phone is unlocked
   (`setUnlockedDeviceRequired`, Android 9 and later). Writing uses the public key, so Advanced logs while the
   phone is locked; reading an earlier day needs the phone unlocked. Expiry and the wipe destroy keys.

## Decision

Option 3.

1. **Records.** A flow is written when it ends; a flow still open is written as a segment at each quarter hour of
   the wall clock, which every midnight falls on (below), so a day holds only its own traffic and nothing waits for
   a long connection to close. Rows are append-only. Each row holds the day, a token of the app (HMAC-SHA-256 of
   the UID under a key derived from that day's key, so it links an app's rows within a day and not across days),
   and the sealed record: all other fields, with the day and the token as associated data. A fresh 96-bit nonce per
   record.
   - **The record's format is version 3.** A flow's name is the server name the connection itself sent, where it
     sent one that is not the public name of an ECH configuration the network part saw, and the name a DNS answer
     gave its address is kept beside it where the two differ, while the answer that gave the flow that name when it
     started is still held in time since the phone started (a stand-in's name always is), since either can be wrong
     (an independent review of 2026-11-09, finding 20); bit 1 of its flags says the flow came in (ADR 0044,
     decision 4). Each record, a segment or an app's lookups, ends with one byte of its app's state over it (ADR
     0046, decision 1): in use, with its notification, in the background, or none and why (no usage access, no
     events before the first unlock, told too late, no app, not told). The network part's Kotlin side reads
     versions 1, 2 and 3, the first two as "not told": version 1, never in a release, stays readable, since debug
     builds on test phones sealed days in it. A record of a version the reader does not know is skipped and
     counted, never read as another, and a state byte the engine never writes, or a byte after it, makes the
     record malformed, skipped and counted. Both sides read one fixture the engine writes, so that the format
     cannot drift between them unseen.
   - **Quarter hours of the wall clock** (an independent review of 2026-11-09, finding 4: a timer stands still
     while the phone sleeps, so a flow open at 22:10 and next written at 06:15 would become one segment of eight
     hours, filed under the evening's day, and a flow that ended in the gap the same). The engine reads the wall
     clock before it counts any byte or lookup, opens a flow or ends one, and first cuts every open segment, and
     each app's lookups, at the quarter hours passed since the last cut, whichever way the clock moved: the segment
     carries its bytes to the end of its own quarter hour, and the next begins at the start of the quarter hour the
     clock reads. So no byte is counted in a segment of another quarter hour, and the quarter hours of a sleep,
     which had none, have no record. The flush the end-to-end test asks for is made on the engine's thread too,
     between counts, and debug builds check that the log's clock is read there alone. In every zone of tzdata,
     every change of the local date since 2011 falls on a quarter hour of UTC (2026f, read on 2026-11-18): every
     offset is a whole number of quarter hours, which puts every midnight on one, and has been since 1979
     (Africa/Monrovia and Pacific/Kiritimati left the last others in 1972 and 1979); and every change of offset
     that changes the date falls on one, as it has since 2011 (Newfoundland, Goose Bay and Moncton changed theirs
     at 00:01 local time until 2010 and 2006, so that the date changed at 02:31 or 03:01 UTC). Kathmandu's +5:45,
     the Chatham Islands' +12:45 and +13:45 and Eucla's +8:45 included, no record therefore spans a change of the
     local date; a clock set to before 2011 in Newfoundland, Goose Bay or Moncton could make one span it, and is
     accepted. The engine reads its clock through one it is handed, which tests move: a sleep of hours ended by no
     packet, by the app's or by the server's, a jump back, a jump forward, and each way a flow ends after the gap.
     The engine's other clocks are in ADR 0044's table.
   - **Two limits are accepted.** The packets the engine holds before a flow opens, a TCP SYN until its server
     accepts, datagrams and lookups until Android names their app, are counted when the flow opens, in its first
     segment: by at most the connect wait for TCP (60 seconds awake, longer in real time if the phone sleeps
     meanwhile), and the owner question and the socket for UDP and lookups (milliseconds). Counting them at their
     arrival would need a segment before the flow's own start. And each count reads the wall clock once: one read
     for each UDP datagram, but a relayed TCP connection is counted by the relay as it hands each read on and by
     the tunnel packet by packet, so about two reads for a small TCP packet and 1.1 for bulk, against the one read
     for each packet the brief set; merging the two counts would place one in the other's quarter hour. The
     reading is the coarse wall clock (ADR 0044's cost note), which lags the wall clock by less than two of the
     kernel's ticks, under 8 ms at 250 Hz, the default, and under 20 ms at 100 Hz, the lowest Linux offers: a byte
     counted in that moment after a quarter hour falls in the quarter hour before, well within the bounds above. A
     flow's outcome or name that changes in a quarter hour after the last count changes after the cut, so the
     segment before keeps the outcome and name it had.
   - **The app's state.** A segment is also cut where its app's state changes, where the timeline of states
     changed (walking back at most 120 seconds over quiet seconds of the new state), back in time as far as the
     engine still holds that flow's bytes second by second; so a segment cut at a quarter hour or at its flow's end
     waits until its seconds' states are told, and one quiet after its app's state changed ends with a part of no
     bytes in the state of its end. The state of a part with bytes is its bytes' seconds'; quiet seconds of
     another state within it, beyond the 120 walked back, are not cut out. While the network part runs and the
     phone is awake, a record waits at most one reading's period after its last second, 5 seconds with the screen
     on and a minute with it off, plus 3 seconds (the 2 a reading leaves for events not reported yet, and the
     second itself), and then the log's usual 30 seconds of gathering: each new second counted asks for a reading,
     and so do a segment held and a reading that leaves seconds waiting, which the network part's Kotlin side makes
     in its turn, and the screen turning off reads once more. In deep sleep nothing runs, so a record waits until
     the phone wakes. If the network part's process (`:network`) dies meanwhile, what waits is lost: the segments
     held and the live flows' open segments, as any record not yet handed to the log is. When the network part
     stops, it reads once more, and what is still not told is written as "not told". A clock set back by a second
     or more writes what waits at once. ADR 0046's "How it is built" gives the rules.
   - **A third kind of row,** first byte 0x44 (ADR 0061, decision 4; built 2026-12-27 in place of the "mark for each day
     that counts" added here on 2026-12-23), of three sorts: a whole hour in which the network part ran and could tell the
     apps' states, which hour not said, six of them in a day making the day count; the apps that came back into the VPN on
     that day; and, for a day that is over and was looked back at, **its sums** by app, state and kind of destination, with
     the trackers blocked in it. The sums say less than the rows they are made from, stand under a key derived from the
     day's last key for them alone (amended 2026-12-28), and are the one row that is ever replaced, where the tracker list
     changed since. Hours and returns are written with a log
     of 30 days alone, sums with one of 7 days too. Each is sealed as a record is, and goes with its day, at a wipe, at
     retention "none" and under ADR 0047's profile. What was read of earlier days stays in memory only while the screen is
     on and "Now" is open.
2. **Keys.** At the first record of a day the network part draws a 256-bit day key, keeps it in memory for that
   day, and stores it only wrapped with the Keystore public key (RSA-OAEP). At midnight the old day key is cleared
   from memory (best effort: the JVM may hold copies); a process that sleeps through midnight clears it at its
   first activity after it, which is any read, write or count, or the expiry job of decision 3. A late record of an
   earlier day draws a key of its own, which does not stay in memory. A day also has a key for each run of the
   network part's process, since a key from an earlier run cannot be unwrapped on a locked phone, so the token
   links an app's rows under one key: a query for one app on one day computes a token for each key of that day.
   The private key is generated in the Keystore and never leaves it: RSA-2048 in StrongBox where the phone has one
   (StrongBox's largest RSA key), otherwise RSA-3072 in the trusted environment; it requires an unlocked device.

   **The sums of all days open by one use of the private key** (amended 2026-12-28; no release before 0.3.0 writes sums).
   A comparison of days reads the sums of up to 29 days, and one use of the private key for each took 2.9 s on a Galaxy A40
   at every opening of "Now". So the key that opens a day's sums, and nothing else of that day, is kept a second time: sealed
   under a key of the past, a random 256-bit key that is stored only wrapped as a day key is, and bound to the day, the day
   key's row and its wrapped form. What this changes and what it does not:
   - *A locked phone* opens no earlier day, since the private key opens the past's key too. *A wipe* takes both.
   - *Expiry* takes a day's kept key in the transaction that takes its rows and its wrapped key.
   - *The past's key* is in memory for one read of the sums, in one task of the log, and is cleared at its end. Who learns it
     can open the sums of the days that were kept with it, from a copy of the file too, and no name, address or time of any
     connection. It is drawn anew each time a day joins, about once a day, so it opens no day that joins later.
   - *Flash remnants:* a day's kept key is written anew at each such time, so flash memory is likelier to hold an old copy of
     it than of the day's own wrapped key. Such a copy opens that day's sums alone, and only with the private key.
   - *It is a copy.* A day's own wrapped key stays, and what does not open, was not kept or could not be written is read by
     that, one use of the private key for that day.
3. **Expiry and wipe.** Retention deletes a day's rows and its wrapped key together. "Delete everything now"
   deletes the database and the Keystore key pair, so nothing left in flash can be read. Retention "none"
   writes nothing: flows stay in memory for the screen and are gone when the network part stops. Expiry does not
   wait for traffic. It runs when the network part's process makes the log, when the tunnel starts, when the
   screen opens, before every read, count and write, and from a job about every six hours (Android's
   JobScheduler); a day past retention is never read back nor written, even before expiry has run. Android
   decides when the job runs; some makers' phones seldom run one for an app the user has not opened in a long
   time; and the job does not survive a restart of the phone, which would need the permission to start at boot,
   which ADR 0034 does not give Advanced. After a restart, the next start of the network part's process expires
   the log. Retention "none" also deletes, at each of those moments, whatever is left, until nothing is. A failure
   on the log's thread is counted and never reaches the tunnel.
   **A shorter retention asks first (2026-12-29).** It deletes the days past it at once and for good. On the network screen a tap can land on it
   by mistake, all the more as what stands above the choices grows while the VPN starts, and a lost month cannot be compared again (ADR 0061,
   decision 4). So where the log holds days that the new retention does not keep, the screen names the choice and how many days go, and they go
   on a second tap alone; where it cannot count them, or not within a second and a half, it asks too. "Set up again" does the same, and its step
   stands at the user's own answer. A question left open closes as the screen is left. A choice that deletes no day is taken at once. "Delete the log now" stays one tap, for
   someone whose phone is about to be checked.
4. **What is not a row.** Lookups that apps send to the network part's own DNS address are counted per app and day, not
   stored one by one; their names live in the flows they named. Flows chained through a tool (W6) keep their
   destination only when the user turns that on.
5. **Bytes.** The engine counts each flow's bytes as they pass, so a flow cut off, refused halfway or reset
   still has its count (W2 counted only connections that ended cleanly).
6. **Checks.** Tests show that the database and its write-ahead log hold no destination in clear, that no
   destination reaches logcat, that the wipe leaves no file and no key, and that an earlier day cannot be read
   while the phone is locked. Over a scripted emulator session, each app's bytes in the log are compared with
   Android's own count (ADR 0022's open check) against the 5 % bar of M4. Tests also show that a day past
   retention is never read and leaves the file when the network part starts again, that a shorter retention
   deletes at once, and that "none" leaves no file and no key; and a model-based test, run inside Advanced on the
   emulator with its own SQLite and Keystore, draws random
   sequences of writes, reads, the clock moving on and back, changes of time zone, restarts, locking,
   changes of retention, wipes, the expiry job, a full or failing database and a failing Keystore, and
   checks after each what must and must not be read back.
7. **Sensor records** ([ADR 0060](0060-sensor-log-and-the-usb-grant.md), decision 3; as amended on 2026-12-22 and 2026-12-23). A
   second kind of record, sealed under the same day keys and tokens, with its own format version, written and read from one
   fixture both sides share, as decision 1 requires of flows. It begins with a byte that no version of the engine's records
   has, so that neither reader takes the other's.
   - **A session that no call touches:** its times, cut at each local midnight, its source or camera, whether Android gave it
     silence away from any call, the screen and the lock at each end, and its ranked candidates or the app Android's record
     named. It is written with the log's next batch.
   - **A day's record:** all else of a day the log ran six hours or more of, with no time: the count and minutes of what
     ran during the phone's own calls, the uses that a call touched, told together for each most likely app, and what
     still ran as the day ended; of each app, of the reasons it is one, only whether it had an accessibility service on,
     was the assistant or was the keyboard (amended 2026-12-25). One for each such day, whatever is in it, always as long
     as any other (2,048 bytes; one that needs more has 8,192, 32,768 or 131,072), written in one batch: the first once a
     quarter of an hour of the next day has passed and Android's usage events of that time were read, or as the tunnel
     stops. With a retention of one day it is never written.

   Both are held in the network part's memory until they are written, and let go of only then: they follow each batch of the
   engine's on their own, so that a Keystore or a disk that fails takes no flow with it, and what it did not take comes with
   the next batch. With no traffic the job of decision 3 writes them. A death of the process loses what is held, an accepted
   limit, as for any record not yet handed to the log.

   Expiry, the wipe and retention "none" cover them as they cover flows: what is held goes at a wipe, and at a retention chosen after
   none, too. Decision 6's tests and the model-based test include them, and a day written with calls at different times and
   without calls holds the same rows, in the same order, sizes and batches, but for the day's record's values.

## With ADR 0047's profile

Under [ADR 0047](0047-profile-for-phones-that-may-be-searched.md)'s profile, "Keep nothing on this phone" (W9), the
log's retention reads 0 whatever is stored (`ConnectionLog.retentionDays`; the stored value is
`storedRetentionDays`), so decision 3's "none" holds: nothing is written, and at each of decision 3's moments whatever
is left is deleted. Turning the profile on stores 0, deletes what is left and has the retention asked again once the
profile is turned off (`NetworkProcess.logFollows`); turning it off restores nothing. What the log cannot reach is
what the engine still holds for it: records made and held for their batches, the segments that wait for their apps'
states (decision 1), and the records a messenger's proxy holds back for ten minutes ([ADR
0052](0052-apps-built-in-proxies.md), decision 5). They are made as for any retention and then dropped by the log,
which writes none of them, so they live only in the network process's memory until their batch, as ADR 0047 decision
6 states, and go with the process. The log not running is what carries ADR 0052's R9 (no proxy kind, flag or counter
recorded) and ADR 0053's decision 8 (c) (no blocked flow recorded) under the profile: neither has a way to the disk
around the log, and the counters the engine keeps for both are set back to nought at each screen-off and screen-on
(ADR 0047, "How it is built (W9, part 3)"). The log's share of a wipe (`NetworkProcess.wipeLog`) is decision 3's
"Delete everything now", waited for at most ten seconds, then its settings, the retention back to none. Decision 6's
model-based test has ADR 0047's switch and its full wipe among its steps (W9, part 1), and since W9's part 3 it runs
the network process's own sequences for them on its log (`logFollows`, `wipeLog`), rather than restating them, and
checks after each step that the stored retention is the model's (review K10 of part 1).

## Left open

- **Day boundaries** follow the phone's time zone at the time of writing; a change of zone can make one day
  shorter or longer. Accepted. So does the wall clock: set back, a flow's later records begin before its earlier
  ones end; each record lies in the quarter hour the clock read when its bytes were counted. A segment the clock's
  setting back cuts ends at the old clock's last reading, and the next begins at the new clock's first, so that
  neither claims a time no clock read. Accepted: the log follows the clock the user sees. Whatever zone a record is
  filed in, it lies within that zone's day, since it lies within one quarter hour of UTC and every change of the
  local date falls on one (decision 1). The network part's Kotlin side reads the zone once for each batch it
  writes, not for each record, since a zone changed in between could file a record under a day whose key was not
  drawn and fail the batch. Its tests check, of every zone the runtime knows, every change of the local date from
  2012 and by the zones' rules ahead, the engine's own cuts in every zone, records filed while the zone changes
  between batches, and a batch filed while the zone changes at every reading, in the function the log files
  every batch with.
- **Keystore behaviour on real phones.** Unlocked-device keys and RSA-OAEP have had vendor bugs. W4 checks them
  on the emulators with Android 10, 11 and 17 and on the A40; where a phone refuses the unlocked-device flag,
  the network part makes the key without it and says so in its health check. A key pair the phone makes with the
  flag but whose private key it cannot use while it has no screen lock counts as refused too, and is deleted before
  the next way is tried: Android 12 made such a pair after a screen lock was removed ("Required super decryption key
  is not in memory"), and its public key went on wrapping day keys that could never be opened again (BH1, unit 3;
  the log's model test on CI run 50055542414).

## Consequences

- No new dependency and no change in APK size; all cryptography is Android's own.
- Beyond the field's tools and Signal's store on two counts: wiped records cannot be read even from flash, and
  a locked phone in someone else's hands does not open earlier days to anyone acting as Advanced. The first
  count holds for the wipe, which destroys the key pair, not for expiry. Expiry deletes a day's rows and wrapped
  keys and overwrites them in the file (`secure_delete`), but the key pair stays, so what flash memory may keep of
  an expired day could still be opened with it on an unlocked phone, by someone who can run code as Advanced and
  recover those remnants. A key pair for each period, destroyed at its expiry, would close that; it needs a spike
  first.
- **Accepted limits.**
  - The day being written is readable by anyone who can run code as Advanced while it runs (a root exploit).
  - The file shows how many rows each day and each app token has, and their sizes, not what they say. The sensor log's have no
    app's token, and nothing of them depends on a call (decision 7).
  - A flow's record has its times, the phone app's too, so the log can show what that app sent around a call (ADR 0060,
    decision 3, amended 2026-12-23).
  - On a phone without a screen lock, "unlocked" is always true, and the lock protection falls away; Advanced's
    onboarding (W9) says so.
  - Reading the log (W5) works only while the phone is unlocked, which is when someone looks.
  - RSA is not safe against a future quantum computer: a copy of the files taken today could be opened then.
    The Keystore offers no post-quantum key wrapping on the Android versions Advanced supports; the day keys'
    short life and the default retention limit what such a copy holds.
- More code of our own than SQLCipher's single key: the record format and the key handling get their own unit
  tests and a review against this ADR before 0.2.0.
