# 0071. The Verifier: a second phone checks what this phone's hardware says

- Status: Accepted (by the maintainer on 2026-12-31: «بله، ساخته شود», "yes, build it", with these put to them: begun without a camera, the QR reader new to Basic, nothing kept on the checked phone without a yes, an unlocked phone not remembered, "reported lost" not
  read but said to be there, and the profile without a memory, which somebody who checks often can guess). For a release after 0.3.0. Built so far: units 1, 2a, 2b and 3, both parts ("As built", at the end).
- Date: 2026-12-31
- Decided by: the maintainer, on a draft made with AI help and audited once by another reader before the build (no critical, 8 major and 9 minor findings, all taken in).
- Builds on: ADRs [0040](0040-own-safety-in-an-untrusted-environment.md) (decision 6, the check from outside), [0045](0045-three-editions-of-one-app.md) (a mode of Basic; Advanced never asks for the camera), [0025](0025-guided-check-and-traffic-facts.md) (facts, no alarms),
  [0047](0047-profile-for-phones-that-may-be-searched.md), [0056](0056-the-phones-identity-in-the-audit.md) (the model as the hardware confirms it), [0035](0035-wireguard-upstream.md) (the QR reader) and [0008](0008-gradle-dependency-verification.md).
- Amends: ADR 0040, where it says that a check from a second phone "closes" an answer made with a leaked key or passed on from another phone. That is so only after a sound first check. ADR 0047, decision 3's table, two rows (decision 8).

## Context

A phone cannot vouch for itself: a changed system can change what Datapavan reads and shows on it. The phone's secure hardware can sign a statement about how the system was started, and another phone can check that statement.

**What the field does.** GrapheneOS's [Auditor](https://attestation.app/about) does this with QR codes and remembers what it saw. It is the model for this record. It checks Pixels from the 6 on, and accepts answers from its own app alone. Google's
[Android OS verification](https://support.google.com/pixelphone/answer/18654246?hl=en) lets a second device check a Pixel with Android 17 through a website; the phone has to reach Google, and its page speaks of no memory. [KeyAttestation](https://github.com/vvb2060/KeyAttestation) can read on one phone a file that another wrote.
None that we found checks a phone of any maker, with no network, and remembers.

**What the others have and this does not:** Google knows which systems are genuine, and Auditor knows the boot key of each model that it supports. Datapavan knows neither. For a recent Pixel both ask for more than this does.

## Decision

### 1. Two roles, and who starts them

The **verifying phone** runs Basic. The **checked phone** runs Basic or Advanced. A check starts on the checked phone, unlocked and with the app open: "Have this phone checked". There is no schedule, no server, no sharing and no export.

### 2. The question: 24 digits

The verifying phone shows 24 digits in six groups of four, and the same digits as a QR code. The checked phone reads the code from a photo that its camera app takes (ADR 0035's way), or the user types the digits, so the checked phone needs no camera permission.

One digit names the format (decision 4), five the pair of phones, sixteen are random and used once, and two catch a slip of typing. A code holds for 30 minutes, so that nobody has to hurry. The digits go into what the hardware signs, so an older answer does not fit.

### 3. The answer: a few QR codes

Up to eight codes of medium density, each with its number, read in any order; "larger codes, more of them" for a damaged or dim screen. One very dense code would do in theory, but was the first to fail in a trial with drawn blur. The codes change by themselves twice a second, with buttons to stop and to step.
They are dark on white whatever the theme, and never mirrored.

An answer is of one of three kinds, and says which:

- **For now only:** one fresh key, which the hardware vouches for, deleted at the end.
- **First answer of a phone that wants to be recognised:** a lasting key as well (decision 5).
- **Later answer:** a fresh key, tied to the lasting one.

### 4. Two versions of the app

The first digit is the highest format that the verifying phone knows. The checked phone answers in the highest that both know, and the answer names it. A format is everything needed to read an answer, the dictionary that shrinks the certificates included, and it does not change once released. Every version of the app
reads and writes all formats released before it, until a record of its own ends one. Where the two have none in common, the screen says which phone needs the update.

### 5. The lasting key, and only after a yes

**The checked phone asks before the codes are shown:** "Only now", which is chosen already, or "Let that phone recognise this one next time". Only the second makes a lasting key, one for each pair of phones.

- **Where the phone offers it (Android 12 and later), an attest key:** a key that can sign nothing but the hardware's statements about other keys. The verifying phone believes such a statement only where the hardware's own list gives the key that one purpose, and says that the key was made in the hardware. By Android's source, later answers then
  need no new certificate from Google, so they should work where Google is blocked. That is measured on phones before it is promised.
- **Elsewhere a signing key,** which signs the whole answer. The fresh key then has a certificate chain of Google's own each time. No certificate that a signing key signed is ever accepted.

The secure chip is tried first, then the trusted environment.

**When a known pair is asked for,** the checked phone says so before it answers: "A phone that checked this one on 12 March asks again", with "Go on" and "Answer as a new phone". The second answers as if there were no such key, and the verifying phone is not told that there is one.
**The list** "Phones that can recognise this one" stands without dates or names, by the last digits of each pair ("As built", unit 3b), with "Forget" for each and for all: a list with dates would show whom its owner asked for help.

### 6. What the verifying phone checks

**In every answer:** the digits; each signature up to one of Google's roots; the certificates' dates, by the rule that the phone's own check follows (`AttestationChain`); Google's list of withdrawn keys, whose age is shown; secure hardware and not software; the hardware's own list for every value that is told; and that a genuine Datapavan asked for the key:
Basic, Basic from Google Play or Advanced, each by the signing keys in `data/app-signers`. Who asked is the system's word, worth as much as the state of the system beside it. Debug builds and test roots are accepted in debug builds alone.

**In a first answer with an attest key, the lasting key's statement and the fresh key's are held against each other.** The same in both: the security level, the lock state, the boot state, the boot key and boot hash, Android's version, the three patch levels, and the app. Each its own: the purpose (one attests, the other signs) and the challenge, made
from the same digits and the key's role. Both must have been made in the hardware. Where anything differs, the check was not made.

**In a later answer,** the fresh key's statement is held against what is remembered:

- The lasting key, the security level and the app must be the same; else the phone did not answer as the one that is remembered.
- The lock state, the boot state and the boot key are expected to be the same, and a difference is told first. Android's hardware ends the lasting key when one of them changes, so mostly a new key comes with it.
- Android's version and the patch levels may be newer, which is remembered as the ordinary case. Older is told.
- The boot hash changes with each update. It is told only where version and patch level stayed the same.
- The lasting key's certificates are held against the newest list of withdrawn keys again, but not against their dates. **This gives up a protection of Google's:** remotely issued certificates live for weeks, so that a break is answered quickly. Without this, a phone that cannot reach Google could not be checked again. Auditor does the same.

**A change between a remotely issued and a factory certificate is not told.** On a phone that has both, Android goes from one to the other by itself when it cannot reach Google.

A stranger's certificates are hostile input: size limits first, then joining and unpacking in an isolated process, the structure in Rust, and Android's certificate code in an isolated process too.

### 7. What is remembered, and where

On the verifying phone, sealed under a Keystore key and never in a backup, after a yes there: the lasting key's public half, the serial numbers of its certificates, the values of decision 6, the model where the hardware confirmed it, the first and the last day, and a name if the user gives one ("Phone 1" otherwise). No list of all checks.

After any change but an update the old values stay, until the user chooses "Remember this from now on". A phone with an unlocked bootloader is shown and not remembered: its system can say anything, and "no change" would mean nothing.

Nothing is remembered on the checked phone but its key, since unlocking the bootloader wipes the phone and its memory with it (ADR 0040).

### 8. Under "Keep nothing on this phone"

Both roles are there. The checked phone answers "for now only", as every phone does until its owner chooses otherwise, and does not offer the other choice. The verifying phone remembers until its screen turns off. Turning the setting on, a wipe and the panic answer delete the memory and the lasting keys.

The verifying phone's words never name the setting. **On the checked phone it stands behind a tap of its own** (decided by the maintainer on 2027-01-01, in the place of a sentence on the page for the digits that named it). Two people look at that page, one who reads the digits out and one who types them, so it is the
same with the setting on and off: the same words, and the button "Let that phone recognise this one" always there. With the setting on, the page behind that button says: "This phone cannot let another phone recognise it. The check gives the same result without that." It has "Answer for now only" and no yes. Only a tap on
"Why?" there says: "With 'Keep nothing on this phone' that phone cannot recognise this one next time. Somebody who checks often, or asks you to let it, can guess that this is on." A screen reader says nothing of it before that tap.

### 9. The words

Three kinds of result: no change seen, something changed, the check could not be made. The last is never shown as either of the others. No "safe", "secure", "normal" or "passed", no green tick, no score.

- **First check:** "There is nothing to compare with yet. The hardware says: … At the next check, Datapavan can say whether the key or the system's state has changed."
- **For now only:** the same, with "Nothing is kept of this check, so the next one will be a first one too."
- **No change:** "No change seen", and under it: "The same key answered. Nothing but updates differs from the check of 12 March." Not "since 12 March", as this record had it until 2027-01-01: after a change that was found and not accepted the old values stay (decision 7), so the next
  check knows nothing of it, and no sentence may speak as if it did. For the same reason a change is told beside "what is remembered", and never beside "the last check".
- **Not recognised:** "This phone did not answer as the one you remember. It answered for now only, was reset, had Datapavan's data deleted, or is another phone."
- **Under each of these, always:** "This check does not find apps that spy. It looks only at the system itself and at how it was started. It also does not see a break-in that changes nothing there."

Each change names its ordinary causes, and none makes the owner the one who did it. Where the hardware confirms the model, it stands large, with "Is this the model of the phone you are checking?", what to compare it with, and that the same model proves nothing. For a recent Pixel the first check names Auditor as the closer check.

Dates, digits, the boot key and "2 of 3" are set apart, so that they read in the right order in Persian and Arabic too. The digits can be typed in Latin, Persian or Arabic figures.

### 10. Phones that cannot answer fully

| Phone | What is said |
|---|---|
| Android 10 and 11 | The states, and that the model cannot be confirmed |
| Remotely issued certificates alone (every phone launched with Android 16 or later), and none left | "This phone has to reach Google over the internet before it can answer. Datapavan does not connect for this: Android fetches the keys by itself." And what to do where the network blocks Google. For a lasting signing key this comes back each time they run out; with an attest key at the first check alone |
| Factory certificates, or both kinds | Answers without a network |
| No attestation, or one in software under Google's root | On the checking phone: "The other phone's hardware did not answer, so this check can say nothing about it." |
| Google's test root or Android's published one, under which software answers too | "The answer was signed with a test key that anyone can use. So it proves nothing." With the phones that answer so by themselves, and that on any other it is a serious warning |
| Another maker's root | "The answer does not lead to Google's certificate, as the list on this phone has it. Some phones sold without Google's services are made so." With the list's date, and that on a phone sold with Google Play it is a serious warning if it stays so after an update |
| Locked with a system's own key | The boot key, to compare with the one that its project publishes |

### 11. Reading the codes

ZXing's core, which Advanced has already (ADR 0035), in an isolated process; new to Basic, so ADR 0008 and the rule on dependencies in CONTRIBUTING.md apply. No other library.

**First without the camera permission:** the phone's camera app takes a photo of each code for Datapavan, which deletes its file once it is read, or the user picks pictures. The page says that picked pictures, and any copy that the camera app keeps, stay in the gallery and perhaps in a cloud, with the phone's certificates in them.

**Then a live camera in Basic,** by Android's own interface, asked for at "Scan" and given back afterwards where Android allows it (13 and later). Android ends the app with it, so it is not given back while a result stands on the page that Android keeps nothing of ("As built", unit 3b). No frame is kept. This is new code and not today's reader moved: frames go to the isolated process through shared memory, which has to last for a scan. From then on somebody who refuses the permission
can only pick pictures, since [Android](https://developer.android.com/reference/android/provider/MediaStore) keeps the camera app from an app that declares the permission and does not hold it.

## What it cannot do

- **Tell which phone answered at a first check.** A phone could pass the question to another, sound one. This is an open problem for everybody ([Parno, 2008](https://www.usenix.org/legacy/event/hotsec08/tech/full_papers/parno/parno_html/index.html)). A first check while the phone is new, and the model, make it less likely.
- **See a break-in that leaves the bootloader locked,** or any spying app.
- **See an attestation key that leaked** and is not yet on Google's list, at a first check.
- **Prove anything to somebody whose phone is checked:** only the verifying phone's owner knows whether that phone can be relied on.

## Privacy

**What the other phone gets,** said on the checked phone before the codes, and in PRIVACY.md:

- the lock state, the boot state, the boot key and hash, Android's version and the patch levels; the maker and model, where confirmed; which edition of Datapavan answered, and its version; when the key was made; on newer hardware a hash of the system's modules;
- the certificates. Remotely issued ones also say about how many the phone was given in the last 30 days, its patch level and boot state at that time, and **whether it was reported lost** ([Android](https://source.android.com/docs/security/features/keystore/attestation)). Datapavan does not read or show this part, and says that it is in there. Factory
  certificates can name a serial number of the phone or of its batch, by which two verifying phones can tell that they saw the same one.

Nothing from the audit is in it: no app, no finding, no use of the phone. A changed copy of the app can keep all that it was sent.

**Two verifying phones cannot match a phone by its lasting keys, unless they share the five digits of their pair.** That is why the checked phone names the pair first.

**What this does not prevent:** somebody who can force a person to open an app can force this too, and may ask for it again and again. The answer tells them no more than the list above. The help page says so, and that a refusal can be noticed.

## Checks

- **Forged answers, made by the tests with keys and roots of their own,** each refused for its own reason: another question's answer, or the same twice; a certificate added below the attested key; an attest key with another purpose, or one that was brought in and not made there; a fresh key signed by another; two statements that differ in any value of decision 6;
  a value that only the system's list holds; software, test, published and unknown roots; a withdrawn key, at the first check and later; a certificate out of date; another app, or Datapavan with another signer; mixed, missing, cut and oversized codes; an unknown format.
- **Each change alone is told, and nothing else.** From a remote to a factory certificate and back: nothing is told.
- **Each check taken out must make a test fail,** as must "could not be made" shown as "no change", the setting's name in an answer or a result, a lasting key without a yes, and a test root in a release build. The parsers are fuzzed.
- **Two emulators:** the whole way between two editions, two languages and two versions of the app, typed and by picture, and under the profile. Their hardware is software, so a release build must refuse them.
- **Real phones, before each is claimed:** reading between real screens, a small, a cracked and a dim one among them; how long an old secure chip takes to make the keys; both kinds of lasting key; a later answer with no network after the certificates ran out; the model asked for in a key that an attest key signs; a reset; an update.
- **A phone checked, unlocked and checked again.** Until that was done, the release notes say that it was not.

## Units

1. **The core,** nothing to see: the format, the parser's new fields, the check of a chain whose key was made elsewhere, the answer "for now only".
2. **2a. One check, nothing kept:** digits typed or photographed, codes read from pictures, both editions, no camera permission. With the words in all languages, the TalkBack walk, the help page, PRIVACY.md and the test with people. The first useful thing.
   **2b. The live camera** in Basic, with spoken aiming: "No code seen", "Move closer", "Hold still", "2 of 3".
3. **The memory:** the lasting keys, the changes, the list, the rows in ADR 0047's table. Until it is out, the release notes do not say that Datapavan sees a change. In two parts: **3a**, all of it as data, and **3b**, its pages and words.
4. **Boot keys that projects publish** (ADR 0040, decision 7), so that a system can be named.

**Before 2a goes out** about five people try it, one who uses a screen reader among them, with this question: "Would this check tell you if somebody had put a spying app on this phone?" The right answer is no. Unless most say so, it does not ship. The same again before unit 3, with "No change seen".

## Consequences

- A person with two phones can ask one about the other, of any make, with no network of Datapavan's own, and later see whether the system's state changed.
- **Accepted:** as it comes, nothing is remembered, so whoever wants to see a change has to say yes on both phones.
- **Accepted:** people under "Keep nothing on this phone", who may need the comparison most, do not get it.
- **Accepted:** the answer cannot be typed, so somebody who cannot see and checks alone still has to point one phone at the other. A touch of the two phones (NFC) is looked at if the test shows that this fails.
- **Accepted:** the preset dictionary knows few makers' certificates, so some phones need more codes than others.
- Basic gets a reader and a writer of QR codes, and in 2b the camera permission.
- **Accepted:** with 2b the photo by the camera app goes from Basic, unless the permission is held: for the codes of an answer, and on a checked phone with Basic for the digits' code, which are typed there.

## As built

**Unit 1** (2026-12-31), in `core/engine/src/answer.rs` and the two `verifier` packages of `android/shared` and `android/app`. What the decision left open, and what the build showed:

- **Packing is Android's own zlib on both sides,** a stream that names its dictionary (RFC 1950), with room for 8 KiB taken once. The Rust engine that Basic carries has no DEFLATE, and this adds no library. The layout inside is read in Rust.
- **The dictionary** is 17 certificates of Google's test data, 12,963 bytes, in `android/shared/src/main/resources/verifier/answer-1.dictionary` (Apache-2.0; NOTICE). It costs 10,541 bytes in an APK; the reader and the parser's new facts cost 2 to 4 KB in each native library.
  Measured on the corpus, each phone against a dictionary without the certificates that it alone has (the shortest two share one): 588 to 1,645 bytes for keys like Datapavan's, one to three codes, against 1,717 to 2,093 without one.
- **The root is not in the answer,** so one that is not Google's is told by the name that the last certificate gives it. A false name gains nothing: every such answer is refused.
- **For now only, the model goes before the chip:** a key with the phone's model is tried in the chip and in the trusted environment before one without it in either. This differs from decision 5's "the secure chip is tried first", which stands for a lasting key: a chip adds little to a key that is
  deleted at once, and at a first check the model is the only thing that speaks against another phone's answer.
- **For now only, the key's purpose and origin are not asked:** they decide whether a certificate that the key signs is believed, and there is none. The parser tells them for unit 3.
- **The codes for a dim or cracked screen** are of version 15 at level M, 412 bytes each: eight of them carry the longest answer measured, 2,839 bytes (a Pixel 3's, RSA). Coarser ones were tried on paper and carry too little.

**Unit 2a, what lies under its screens** (2026-12-31). No screen, no words, and not yet seen on a phone or an emulator: `scripts/verify-second-phone.sh` is written for that, and drives the debug builds' commands.

- **Two isolated processes, not one,** of a service of the check's own (`SecondPhoneService`) and never the audit's parsers: one reads the pictures and joins the codes, the other, started for the one answer, unpacks and checks it. So a picture that took over the first cannot also write the result. The app holds
  every number and byte that comes back to its bounds again, and a process that stops or stays silent is a reason of its own.
- **The 30 minutes and the one answer** are held in the app (`Asked`), which is the only way to the check. A test names every place in the sources that may call each part.
- **ZXing is in the shared module now,** for both editions: the reader that Advanced's import of a WireGuard configuration brought, with the same five tries, and a writer. A code's bytes are taken as they were written; its text would change some of them.
- **Photos** go through the phone's camera app into a file of the app's own, deleted once read, as ADR 0035 has it. The app's start deletes those older than a question holds, not younger ones: Android may end the app while the camera has the screen. It deletes a key that a killed process left at once.
- **Size:** Basic's release APK grew by 66,076 bytes, to 5,774,880, for ZXing, the readers and the sweep; Advanced, which had ZXing, has 18,193,026. No native library changed.
- **A debug build refuses what a release build refuses** until the lab puts a file into its folder; only then do test roots and test builds count.

**Unit 2a, its words** (2026-12-31), in all eight languages since 2027-01-01, by ADR 0030's round: one model translated, two read alone, a third settled. No native speaker has read them.

- **Five sentences of this record were changed after one reading of all the words,** before anybody was asked: the one that stands under every result, since nobody can translate or keep in mind "leaves the start of the system as it was"; the question under the model, which sent the reader to the phone in
  their own hand; the one on reaching the internet, which is not enough where Google is blocked, and which said of Advanced that it does not use it; and the two on a test key and on another maker's root, which gave the harmless cause alone. The name of the button and on which phone a sentence stands were set right with them.
- **"This phone" is always the one that shows the text.** What could not be made says one of four things of the other phone: nothing at all, that it stays open, a serious warning, or something about the app that answered and not the phone.
- **Words of care** stand before the start of both roles and above every result that is or may be a serious sign, a system with a key of its own among them. They say "someone else", and never that the phone's owner did it.

**Unit 2a, its pages** (2026-12-31). `scripts/verify-second-phone.sh` walks them once in each role, on emulators; no phone has shown them yet.

- **Where they are:** in Basic two buttons on the phone's page, under the hardware check, one for each role; in Advanced a row in the settings, under "This phone", for the one role it has.
- **What outlives a page.** On the checking phone the digits with the moment they were shown, the codes already read and a result: across a rotation in memory, and where Android ends the app, as behind a camera app, in the state that Android itself keeps for a screen, never in a file. The app holds the codes unread, and
  gives them back to a reader's process of their own; the photo that comes back with the page is read after them. The 30 minutes go on meanwhile, and after a restart of the phone the digits hold no more.
- **On the checked phone the answer and the typed digits outlive a rotation, in memory alone:** people turn a phone to show a code, and the other one would have to start reading again. Nothing of them is in what Android keeps for a screen: where Android ends the app or its screen, the answer is gone, and the page says so and asks for the digits again.
- **The codes** stand still from the start for a person who has turned animations off or uses a screen reader, and stepping to the next holds it. The screen stays on while a code shows. The sentence under a code says which of the two it is, and the filled button is the next to be tapped.
- **A result's order:** the model with its question, then what the hardware says, then "About this check" over what it does not say: the edition that answered, the day of the list of withdrawn keys, and that nothing is kept, so that there is nothing to compare with. Decision 9 has that last sentence first: it says the least, and stood above a warning.
- **Digits whose half hour is over** are taken from the page, which says so, before anybody photographs codes for them.
- **A reader's process that ends with a picture** costs that picture alone: the app gives the codes from before to the next process. Where that one ends of them too, they are lost, and the page says it.
- **Under "Keep nothing on this phone"** (ADR 0047) no page comes back once Android has ended the app, as nothing of a session does: the check begins anew, and a photo that the camera took meanwhile is deleted at the start.
- **The digits on both phones** stand in two lines of three groups, in the same figures, whichever the keyboard writes: groups of Arabic figures would stand in the reverse order.
- **On a phone that lies on its side** the page of the codes opens at the code: under the title its end was cut off (seen on the first look at the pages, 2027-01-01).
- **A photo's file is deleted before its picture is read:** the open file goes to the reader, and no name of it is left.
- **A camera app that crashes as it opens** takes the check with it: Android ends the crashed app's screen and the one beneath it, which is ours (seen on emulators of Android 12 and 14 without a camera). Nothing of ours can hold that. The photo's file is deleted, and the check begins anew.
- **The answer's format** comes with the reason where it is another one, so that the page names the phone that needs the update (decision 4).
- **A result has the line that leads to the page on Datapavan's mistakes,** as every page that judges (ADR 0039, gate 7).
- **Size:** Basic's release APK grew by 135,480 bytes, to 5,910,360, and Advanced's by 75,876, to 18,268,902, with the words in English alone. No native library changed.

**Unit 2b, the live camera** (2027-01-01), in Basic alone, from Google Play too, by Camera2 and no library (`verifier/LiveCamera.kt`, `ScanFrames.kt`, `Aiming.kt`; `ui/SecondPhoneCamera.kt`). **No real camera has read a code with it yet:** its frames were drawn by the tests, and what follows about reading is measured on those.

- **The permission** stands in a manifest of its own, which the build adds to Basic's variants. Advanced's build fails where a merged manifest holds it, and Basic's where a camera would be needed to install it.
- **It is asked for by the button "Scan" and nowhere else.** Above the button stand what the camera is for, that no picture is kept, what becomes of the permission, and from Android 12 on that Android itself notes the use, where anyone who opens the phone's settings can see it. After a no the page says how to go on with pictures, and asks nothing by itself.
- **Given back as the app is left, once the check is over** (from Android 13 on): with "Done", and also with the home screen over a result, which is the ordinary way out. Android takes it a minute after Basic is out of sight, or at once where Basic's process ends, and ends the process with it. So it is never given back before a check is over: behind Android's picker that would
  end the check. A result comes back from what was kept for its page, but not under "Keep nothing on this phone", and no longer than Android keeps it: under each result stands "Read this before you leave Datapavan. It may be gone when you come back." (Of a result that is held against what is remembered nothing is kept, and there the permission stays until "Done": unit 3b.) A check that is left in the middle keeps the permission until the app is opened and left again. Whoever comes back from a result within
  the minute and begins another check has it with the giving back under way: a minute in the picker then ends the process, and the page comes back as after any end by Android. On Android 10 to 12 the page says that the permission stays.
- **The photo by the camera app** is offered only while the permission is held, and then beside "Scan". On the checked phone Basic never asks for the camera (decision 2), so there the digits are typed, unless the permission is held from a check of another phone. Advanced goes on as before.
- **The camera is on while its page is in front,** and no longer: closed as Android pauses the screen, and where another window has the touches, as the notifications or the other half of a split screen; the page then says that it is off. It opens again with the page, and not by itself where Android had ended the app. It goes off when nothing
  new was read for three minutes, since it keeps the screen on.
- **A frame's way:** the brightness alone, from the camera's memory into one piece of shared memory that the isolated process may only read, one frame at a time. What comes meanwhile is let go. The memory is overwritten as the scan ends. The app's own process copies the bytes and looks at none. The process that reads the frames is the one that reads pictures, so codes from both make one answer.
  Where it ends of a frame, the camera goes off, and the codes go to the next process.
- **A frame is up to 1,440 by 1,080 pixels,** or 1,920 by 1,080 where the camera has no such size. Beside the picture on the screen Android promises no frame larger than the display, so on a phone with a small one the larger is tried first and the promised one after it.
- **It shows the middle half of what the camera sees, in each direction** (Camera2's crop, which Android 10 has too; less where the camera or its sensor cannot). The page says "Start about a hand's length above them": at 18 cm a module of the denser code, on a display 70 mm wide, has 3.1 to 3.8 pixels of a usual main camera's whole picture, and 6.2 to 7.5 of its middle. That is by calculation, for lenses of 23 to 28 mm. Drawn frames of 6.2 pixels read with a blur of
  2 pixels, those of 7 with 2.5. The code is whole in the frame from about 13 cm on, and has five pixels a module until 22 to 27 cm.
- **Where no code is found the middle of the frame is looked at once more, drawn twice as large.** ZXing finds no corners in a code that is small and a little blurred, so "Move closer" was almost never said (the review of 2027-01-01). Now such a code mostly reads, and where it does not it is told as small: of drawn frames with 2.8 pixels a module and a blur of 1.3, nearly all. One still smaller looks like nothing, and so does one that is cut off. So the words for nothing are
  "No code seen. Try closer, then farther away."
- **A frame that could not be looked at** ends the scan, and is never told as one without a code.
- **The reader knows how large our codes are.** ZXing estimates the number of modules from the corners, and an estimate that is two in a hundred off reads nothing. Of ten drawn frames of the denser code, five pixels a module and a little blurred, ZXing's own way read one and this one ten. A photo or a picture that ZXing's ways do not read is tried by the known sizes too, the digits' code on the checked phone among them; Advanced's import of a WireGuard configuration knows no size and reads as before.
- **The words** are chosen from the frames of the last second. Words stand for three seconds at least, and a number, "2 of 3", is told after one. "Move closer" is said of a code that is found and does not read, with under five pixels a module; "Hold still" from there on. They stand above the picture as text that a screen reader speaks as it changes. There is no colour, no sound and no vibration in it.
  Beside the four of this record there are: that a code was read already, that it is not one of ours or of another answer, and that the codes did not fit together.
- **Not known before a phone has shown it:** how near a phone has to be held, whether its camera is sharp there, stripes that a screen makes in a camera's picture, how many frames a slow phone reads in a second, and what Android's switch that turns all cameras off does to the page. Under that switch Android gives black pictures, and the page then says that no code is seen. Which lens a phone with several takes for the middle of its picture, too: one for far things would not be sharp at a hand's length.
- **No torch:** it would shine on a screen that gives its own light.
- **Android's own note of the camera's use** is named in the app under "What it cannot hide", among the limits of "Keep nothing on this phone" (ADR 0047), in Basic from Android 12 on.
- **What no test asks:** that Android closes, gives back, zooms and focuses as the lines say that ask it to, for the tests read those lines and no more, and the emulator's check sees closing and giving back alone; the live camera in one half of a split screen; its going off after three minutes on a screen; and whether a screen reader speaks the reason why the camera went off, which stands on its page as that opens.
- **Size:** Basic's code grew by 62 KB, and its release APK is 6,121,428 bytes, with 2a's words in all eight languages and these in English alone. Advanced's has none of the live camera's code. No native library changed.

**Unit 3a, what lies under the memory's pages** (2027-01-01), in `verifier/Recognisers.kt` (the checked phone's lasting keys), `RememberedPhones.kt`, `SealedPhones.kt` and `Told.kt` (the phone that checks), `AnswerCheck.kt` and `answer.rs`. **No page has it and no word of it is in front of a user:** only the debug builds' commands
make a lasting key or remember a phone. **No hardware has shown any of it yet,** neither kind of lasting key: what follows is held by tests with keys of their own, and `scripts/verify-second-memory.sh` asks emulators, whose keys are in software under a test root.

- **The format** is still the first. The two kinds of answer that it had named and refused are read now: how the lasting key vouches, the fresh key's certificates, in a first answer the lasting key's, and behind all of it, where the lasting key signs, its signature. A Datapavan with units 1 and 2 alone says of such an answer that the other phone's is newer. **So they may go into format 1 only as long as
  no release has it** (decision 4). **A gate for the release that first has 2a or 2b:** if the pages of 3b are not in it, the two kinds become format 2 before its tag, also where this unit's reader is in it. The digits are all that tells the checked phone whether the other one can remember it, and an offer to one
  that cannot ends in a check that is not made.
- **Until 3b the pages read an answer for now only, as before.** One with a lasting key is told there as a newer version's, and what only a memory can give has no words yet.
- **The order of the keys** is the kind first and then the place: an attest key in the secure chip, one in the trusted environment, a signing key in the chip, one in the trusted environment. Each is tried with a fresh key and all, and leaves nothing where the two together fail. The fresh key asks for the model first, and is made without it where the phone refuses.
- **What the checked phone keeps is the key alone,** in Android's keystore. Its name there holds the kind, the place and the five digits. The day that decision 5's question names is the one that the keystore has for the key; no file has it, but whoever can run code as Datapavan can ask for it. The list is given in the order of the digits.
  **No day is given for a signing key on Android 12 and later:** by Android's source the update from 11 to 12 writes down its own day for every key that it finds, and those keys are all of that kind.
- **Where the lasting key works no more,** as Android has it after a change of how the system is started, the phone does not answer as a new one by itself: it says so to its owner, who can. Nor is the key deleted for one failure.
- **"Answer as a new phone" with a yes** puts a new key in the old one's place, once the answer with it is shown. With "Only now" the old one stays, until it is forgotten in the list.
- **A lasting key can stay whose answer nobody read:** where the app was ended just then, or the page with the codes was left. It stands in the list, and is of no use to anybody.
- **Without "Let that phone recognise this one next time" nothing makes a lasting key,** and the yes is a thing that is handed over, in both roles. It holds no more once everything was forgotten, so that a wipe is not followed by what was under way.
  A first answer that is being made then ends before its next key, without an answer, since the wipe waits for it. An answer for now only is made to its end. What is kept of this check goes last of the audit's stores, so that nothing else of them waits.
- **The two statements of a first answer are held against each other where the lasting key signs too,** and not only where it attests: there the fresh key could be another phone's. And in every answer with a lasting key both have to be made in the hardware, each for its one purpose.
- **The signature of a lasting key that signs** is over the digits and the number of the answer's format too, and not only over the answer: the byte that names the format stands outside what is signed, and the digits name the highest that the *asking* phone knows.
- **"The same key answered" is all that a later answer shows.** Whoever holds the phone that is remembered, unlocked, can have it answer for another that lies on the table. So no text says that *this phone* has not changed.
- **The app that has to be the same** is the edition. Which of its genuine signers Android named is compared within one answer and not remembered: Google Play's copy has more than one, and an update of Android may name another.
- **Not remembered is also a phone that is locked and whose system the hardware calls unverified,** for the reason that decision 7 gives for an unlocked one.
- **Told beside decision 6's list:** another model, and a value that the hardware said before and does not say now. One that it says now and did not before counts as an update's.
  The secure chip and the edition are among the differences too: after a new key nothing else would say that the phone answers from a weaker place than before, or by another app. The chip is left out beside an answer for now only: that looks for its place in an order of its own (unit 1), so a sound phone may answer from
  another one each time, and the cause that is told with it would be false.
- **An update that could not be written down** is told with "no change": the next check is then held against the older values, and would not tell a phone that went back to them.
- **The first day begins anew with "Remember this from now on":** it is the day on which the values became what each check is held against, and no day since which nothing changed. It is never before the day of the list of withdrawn keys that the answer was held against, so that a clock which lost its time does not make it years.
- **What is remembered is one file,** sealed with AES-256-GCM under a key of its own, and there only while a phone is remembered. It is read back once it is written, since Android's own class for such files only logs that the disk failed. Where it cannot be opened now, no check is made, rather than one that looks like a first. Where it never opens again that is said until the user has all of it forgotten. There is room for
  50 phones, and for 40 signs of a name. The digits of a new pair are never those of a phone that is remembered, so none are given while that cannot be read.
- **That key works on an unlocked phone alone, but not on Android 12 to 14.** There Android refuses such a key on a phone without a screen lock, deletes it as the screen lock is taken off, and does not let it be used after an unlocking by a face
  ([Android](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder#setUnlockedDeviceRequired(boolean)), which advises it from 15 on; [CI flakes](../ci-flakes.md), "Known failures of Android"). Nothing could be remembered on the first, and on the second all of it would be
  lost, which reads as if something had happened to the other phone. **What it costs:** on those versions whoever can run code as Datapavan can open the file on a locked phone too. Nobody else gains by it: the key does not leave the keystore, and the file is in no backup. A key made there stays as it is after an
  update to 15, until all is forgotten once. One made on 10 or 11 keeps its tie after an update to 12, and what 12 does with it has not been seen.
- **Under "Keep nothing on this phone"** the same is in memory until the screen turns off. Turning it on deletes the file, its key and the lasting keys, and the next start finishes what was cut short; a wipe takes them too, and "Forgot the code" without that setting does not, as it takes nothing of the audit's (ADR 0047).
- **Emulators are unlocked phones,** which nothing remembers. A second switch in the lab's folder lets a debug build remember one, and only a test's. The script asks for the refusal first.
- **Not known before a phone has shown it,** beside what "Checks" names: whether a phone that offers attest keys makes them in its chip; whether Android still has the lasting key after an update of the system or of Datapavan; and how long a first answer takes, with two keys in an old chip.
- **Size:** Basic's release APK grew by 18,816 bytes, to 6,140,244. Advanced's is 18,354,554, with 2a's words in all eight languages, which its figure above did not have. Both are of before the mends that the review brought.

**Unit 3b, the memory's pages** (2027-01-01), in `ui/SecondPhoneMemory.kt`, `SecondPhoneScreens.kt` and `SecondPhoneWords.kt`, over `verifier/CheckedFlow.kt` and `CheckingFlow.kt`. In English alone until ADR 0030's round. **No hardware has shown a lasting key yet,** so the offer to remember says that some phones
may not be recognised at a later check though nothing changed on them. What the decision left open, each taken the careful way:

- **For now only is what "Go on" does,** under the digits, as before. "Let that phone recognise this one" stands beneath it and opens a page: what is made and kept, who can see it, what the other phone keeps, how to end it, and that the check gives the same without it. The button there makes the lasting key, and nothing else does.
- **A photo of the digits' code** fills them into the field and answers nothing by itself: there the choice stands, and the digits can be compared. That is one tap more than in 2a.
- **Whether the phone that asks can recognise this one** is looked up once the digits are there, by both ways on. Where it can, that is said before anything is answered. Where the keystore does not say, nothing is answered either, by neither way, and the page says so with "Try again": taken for a no,
  this phone would answer as a new one, which the other tells as a serious warning, and nobody would have chosen it. "Answer as a new phone" leads to the same two ways, for now only and a new key, and the page says that the other phone is not told of the old one.
- **Under "Keep nothing on this phone"** the page without a choice (decision 8) stands in the place of each page that speaks of a new key: the choice, and "Answer as a new phone" and "This phone cannot answer as before", should the setting be turned on while one of them is open. It gives no error as the cause and no other
  try, since neither is true. **What is left:** whoever insists on the tap still learns that something stands in the way, and can ask why; and a phone that has the setting on never answers as one that wants to be recognised. What an answer leaves on the phone is told by the answer and not by what was tapped.
- **"Phones that can recognise this one"** is a button at the end of the first page of "Have this phone checked", in both editions, and nowhere else. No name and no date stands there.
- **The last two digits of a pair stand in either list,** and more only where two entries of that list end the same, up to all five. Without any nobody could tell which to forget, and whoever compares the two phones compares the endings. Until the review of 3b all five stood there. They are the pair itself: whoever had the
  phone open could compose a question for it, and was told the day that the list leaves out. A screen reader spells the digits on both phones, and the tags of the entries hold no more of them. **What is left:** whoever knows a pair from elsewhere, or tries the thousand that end as the list shows, and has the phone open, is
  told that day by the page of a phone that is known; and whoever can open both phones can tell that one was let recognise the other. Signing keys on Android 12 and later have no day to be told.
- **What agreeing costs is said before the yes:** that ending it shows on the other phone, which then says that it does not recognise this one; and both lists of what is kept, whole. Here that is the key, with the five digits in its name and the day that Android notes; there also the public half of the key, the numbers of
  the certificates and the five digits.
- **As what this phone answers** stands under the codes too, with a new key and as the one that is known: a tap meant for the page before may have chosen it.
- **Under "Not recognised" the last sentence is "Until you know why",** and not "who changed that phone", which stays under a change: nobody is known to have changed it, and its owner may be reading along.
- **The name that is typed** is asked not to be learned by the keyboard, and is not corrected, whatever the setting says: in the keyboard's suggestions it would outlive "Forget". Keyboards may ignore that.
- **"Forget all of them"** stands beneath either list, apart from its entries in place, look and words, and the entries are a list for a screen reader.
- **"Phones that this one remembers"** is a button on the first page of "Check another phone", and a later check begins at the page of one. Both buttons are always there, whether or not something is behind them.
- **No check is begun while what is remembered cannot be read,** and a page says why: without it, every check would look like a first one. One that never opens again can be forgotten there.
- **Each kind of result is a page of its own,** with a title, a tag and first words that no other has. That nothing differs is not said of a phone that was not recognised. The words of care stand above every change and every phone that was not recognised.
- **What the two days say.** On the page of a phone that is remembered the first is "Remembered, or remembered anew, on", and the last "What stands below is of the check of". The first stays there because whoever finds a newer day than they know of learns that somebody else tapped
  "Remember this from now on". Until the review of 3b they read as days without a change, also straight after a check that had found one.
- **A day that has not come** is not said, on either phone.
- **A yes is used once,** and made by the tap itself. After a failure the page with the button is asked again, and still says that the key that there was goes.
- **A yes to a lasting key ends with its page.** Whoever goes back before the codes stand there has changed nothing: no further key is made, the new one is thrown away, and the one that there was goes only once the new answer is shown.
- **What outlives a page.** In what Android keeps for a screen there is no name, no pair but in the digits, and no result that was held against what is remembered or could be remembered: where Android ends the app at such a result, the first page says that it is gone. A result for now only, and a check that was not made, come back as before. A
  name that is typed and the phone whose page is open outlive a rotation in memory alone.
- **A result is lost by Datapavan's own doing in one case alone,** the last one here (the review of 3b found two ordinary ones). While the page on Datapavan's mistakes stands over a result, the check waits beneath it in memory, as across a rotation; it ends where the way back is gone, as when a launcher shortcut opens another page. And at a result of which Android keeps
  nothing, leaving the app does not give the camera's permission back, since Android would end the app, and the result with it, a minute later. It goes as the app is left after "Done", or after its next start, with no check open. It is not given back at the start itself: a check begun in that visit would
  have the giving back under way. **What is left:** whoever leaves the app at such a result and never opens it again leaves the permission granted, and the page on the camera therefore promises it after "Done" alone. And whoever left with no check open, comes back within the minute and makes another check has the giving
  back under way, so that its result can still go a minute after they leave. Where a result is gone, the first page says so, accuses nobody, and names the list from which a phone that is remembered is checked again.
- **After an answer with a new key whose page Android ended** the checked phone knows that key, and says so at the same digits; the other one remembers nothing for them. Its page says to choose "Answer as a new phone" then.
- **Forgetting asks once more,** for one and for all, on both phones. What was not done is said, with "Try again".
- **The phone that checks never names the setting.** That it keeps a phone only until its screen turns off is said, since the sentence on what is kept would be false without it.
- **A wipe waits for an answer for now only** that is being made: for its fresh keys, four at the most, and no longer. What it deletes besides goes before (unit 3a).
- **What was seen on emulators** (2027-01-01, CI run 53132625354, before the mends of the review): the pages by taps, whole, on Android 12 with a lasting key that signs and on Android 14 with one that attests. They were looked at by eye on Android 15, and at 200 per cent on 14.
- **What no test asks:** how the pages look in a right-to-left language, and what a screen reader says on them. `scripts/verify-second-memory.sh` walks the pages by taps, the questions before forgetting and their protection from screenshots among them, in a shard of its own, and says what it leaves out.
- **Size, the whole of this record** (unsigned release APKs of two runs on GitHub, 53171353968 for 0.3.0 and 53196155096 for the tree of the release after it, with the words of 3b in English alone): Basic 5,690,946
  to 6,242,744 bytes, 551,798 more (9.7 per cent), nearly all of it this record's. Advanced 17,724,904 to 18,410,310, with four other works of the same release in it. The engine's library on arm64 has 2,093,080 bytes in Advanced, 4,072
  under its bound of 2 MiB.
