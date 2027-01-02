# 0072. A provider's WireGuard file: a shorter way in, and the copy left behind

- Status: Accepted (by the maintainer on 2027-01-02: «بله، می پذیرم», "yes, I accept", with these put to them: the button that deletes comes
  only after the first connection that works and only for a file on the phone itself, the provider's page opens from Datapavan with its
  address fixed in the app, and the downloaded file does not open straight in Datapavan, which costs some four steps). For a release after 0.3.0.
- Date: 2027-01-02
- Decided by: the maintainer, on a draft made with AI help and audited once by another reader before the build (2 critical, 9 major and 11
  minor findings, all taken in).
- Builds on: ADRs [0035](0035-wireguard-upstream.md), [0041](0041-visibility-and-coexistence.md) (the per-tool guides),
  [0047](0047-profile-for-phones-that-may-be-searched.md)
- Amends: ROADMAP.md, v0.2, item 4 (decisions 3 and 4).

## Context

To carry apps through a provider's WireGuard tunnel, the user finds the provider's page, signs in, downloads a file, comes
back, opens Advanced's page, taps "Add from a file" and finds the file. Android's documents screen opens wherever it stood last.

**The downloaded copy stays where the browser put it, with the private key in clear.** Advanced seals its own copy under a
Keystore key; the one beside it is open to three groups:

1. **Apps.** On Android 10, every app that holds the storage permission and targets Android 9 or older, or targets 10 and
   asked for the old storage model. On Android 11 and later, such an app that still targets 10 or older, and every app the
   user gave "all files". On every version, the app that saved the file.
2. **Whoever holds the unlocked phone,** by its file manager or by a computer on USB.
3. **Copies:** a synced folder, a backup, a second download of the same file. A picture of the QR code is open to every app with
   the photos permission and goes along with a gallery's backup.

Whoever has the file can use the tunnel from anywhere. Deleting it does not undo a reading that has already happened.

WireGuard's own app takes `.conf` and `.zip`, deletes nothing and says nothing of the file (its import code, read on 1 January
2027). What other clients do after reading was not read, so nothing is claimed in comparison.

## Decisions

**0. One standing sentence under the ways to add a configuration** says that the file, and a picture of its QR code, holds the
private key, and that the user may want to delete it afterwards. It reaches whoever added a file long ago, cancelled, or chose it
from a cloud folder, which no button can. (Built; for the next release whatever else is in it.)

**1. A button that deletes the chosen file, and only where that is safe.**
- **Offered only** where the file lies in the phone's own storage and the document belongs to one of two places of Android's own
  (`com.android.providers.downloads.documents`, `com.android.externalstorage.documents`), a system app answers for it, and its flags
  allow deleting. Not on a memory card or a USB stick, which another device may need. A cloud folder's provider may carry the same flag and would delete
  the file on its server, for every device. Everywhere else the sentence of decision 0 stands alone. (Narrowed after the build's review, to hold what was
  accepted: the draft had named a third place, `com.android.providers.media.documents`, whose ids do not say which volume holds a file.)
- **Offered only after the configuration's first handshake,** beside that configuration, never at the saving. Until then only the
  parser has accepted the file. Datapavan has no export, and a network that blocks plain WireGuard may leave the user needing the
  same file for another client.
- **Before it is done, a question:** "Delete this file?", the file's name on a line of its own, and "Datapavan cannot give the file back. Keep it if another
  device needs it, or if you could not get a new one." Nothing says that the provider can always make a new one: its site may be blocked, the plan over, or the file an
  employer's.
- **Only the very file that was read.** Its address and a SHA-256 of its bytes are kept in memory with the configuration. The bytes
  are read again just before, and a file that differs is left alone, with a sentence.
- **After it:** "Android says it deleted the file from where you picked it. Any other copy still opens this tunnel until whoever gave you the file cancels its
  key." Never "gone": Android takes the grant back with the deletion, so Datapavan cannot look, and one branch of Android's own
  provider reports success without looking either.
- **Nothing is written down for it.** No lasting grant is taken, since Android would keep a record of the file's address for
  Datapavan. Where the page or the process has ended before the handshake, no button comes; the sentence stands. Under "Keep nothing
  on this phone" that is the usual case, because leaving the page ends it.
- A picture gets no button: Android's picture picker gives no document that could be deleted.

**2. The provider's own page opens from "Add a configuration".**
- One button for each provider whose page a person has read and whose files were tried. It opens in the user's browser, with nothing
  that says where it was opened from. Datapavan sees nothing of the sign-in.
- **The address stands in the app** and is shown in words, to be typed or compared. A data pack never changes it: the page asks for a
  password, so whoever held the data key could otherwise lead users to a page of their own. A wrong address waits for a release.
- One sentence says that they are listed because their sites make these files, and that Datapavan gets nothing from them.
- Before it opens, under "Keep nothing on this phone": the browser keeps the page and the download in its own history, and Datapavan
  closes meanwhile.
- "Add from a file" asks Android's documents screen to begin in Downloads (`EXTRA_INITIAL_URI`), a wish that a maker's screen may
  ignore. Every name and type is taken, as today.

**3. No "open with Datapavan" and no entry in "Share".** ROADMAP.md says that the downloaded file opens straight in Advanced; this
decides against it.
- **What it costs the user:** from the browser's "Open", about four steps: going back, finding the page, "Add", finding the file. For
  somebody unpractised they are the hardest ones. strongSwan, WG Tunnel and AmneziaVPN do declare such an entry; WireGuard's own app
  does not.
- **Why not:** a file from Downloads reaches another app under an address without its name, and with a type that says nothing. So the
  entry would have to take every unknown file and stand in the list for each of them, where whoever holds the phone reads it. And any
  app could put a configuration of its own before the user without having been asked.
- **The weaker form,** "Share" alone, ends at the same confirmation and behind the same lock, but stands in the same lists.
- Decision 2 takes two of the four steps away. Whether the rest stops people is seen in the test with real users. If it does, "Share"
  is looked at again first.

**4. No provider's interface is called, and no account number is typed into Datapavan.** The roadmap's example, a provider whose
account is a number with no password, goes: that number is the whole credential. Nor is a key made on the phone in this record. Proton's
page makes the pair itself and takes no public key (its source). Mullvad's website asks for the private key, and a public one is
registered there only with the account number. Windscribe's was not settled. Such a key can
come back as what it is, a key pair for whoever runs a server, in a record of its own.

**5. The confirmation tells the user what to compare.** Any app may put a file into Downloads under a provider's name. The
confirmation asks the user to compare the address with the text on the page where the file was made. The server's name is no help:
Proton's file names it in a comment alone. The file's own name is shown, and is said to prove nothing.

**6. Pasting is not decided here.** Where a provider's page shows the text beside the download, pasting would leave no file at all.
Against it stand a keyboard's own memory of the clipboard and its copy on other devices. Both are read first, for the keyboards
people use.

## Tried to break it

| What could go wrong | What holds |
|---|---|
| A hostile app puts a provider's file into Downloads first | True today as well. Decision 5 makes it visible to whoever compares; it does not close it |
| The file is replaced between the reading and the button | The bytes are read again, and differ |
| Two files chosen one after the other | The address and the hash belong to the configuration saved from them, not to the last file opened |
| The only copy is deleted, then ours is wiped | Said before the button: Datapavan cannot give it back, and not everyone can get a new one |
| A provider's site is taken over | A typed address would reach it too. The button goes in the next release |
| The button is taken for a recommendation | Said in one sentence; no order of merit, by name |

## What is measured first
On emulators with Android 10 to 17 and one Samsung phone, for a file saved by Chrome, by Firefox and by the maker's browser:
1. whether the document carries the flag for deleting, and who answers for it;
2. whether the file has left Downloads and the recent files afterwards, and whether a maker's bin holds it;
3. how long the grant lives after the page is left;
4. whether the documents screen begins in Downloads.

If 1 or 2 fails on a version, that version has the sentence alone.

## Units
0. The sentence (built).
1. The button that deletes (decision 1) and the line on comparing (5): Kotlin alone. (Built, "As built" below; seen on CI's emulators, on no phone.)
2. The provider's page (2): the address column, its check, the buttons, the first folder.

With each: its strings in eight languages by two readers, `PRIVACY.md` and its page, `docs/VPN.md`, the guide for a phone that may be
searched, the import's check with the profile on and off, and TalkBack.

## As built: the button and the confirmation (2027-01-02)

**The rule** is one pure class (`tunnel/PickedFiles.kt`), its Android side another (`tunnel/PickedDocument.kt`), the page's model holds what is remembered.

- **Remembered** is a file only where it may be deleted: its authority is exactly one of the two, its address is a document's, a system app answers for that
  authority, the document's flags allow deleting, and it is on no card and no stick, asked in this order, so that no other provider is asked anything. "10@..." before an
  authority, as of a work profile, makes it another one. Android 11 and later let Advanced ask who answers, because its package holds `QUERY_ALL_PACKAGES` (ADR
  [0014](0014-v0.1-permissions.md)): no `<queries>` entry was needed.
- **On no card and no stick.** The ids of `com.android.externalstorage.documents` begin with the volume: only `primary:` and `home:` count. Those of Downloads do not name it, and its
  provider lists the Download folder of every volume. So the file is opened, and its own descriptor says where it lies (`/proc/self/fd`). Only the names under which Android opens the phone's own
  storage count: `/storage/emulated/`, the views of it under `/mnt/`, and `/data/media/` beneath them. It is this list and not one of the places to refuse, because Android's MediaProvider opens under
  `/mnt/user/0/`, a card's files too, and a name not thought of would pass for the phone. So a phone whose maker opens files under another name gets no button, and the sentence stands. A file picked
  from "Recent" or from the lists of documents and pictures, where Android's provider for media can answer, gets none either.
- **"After its first handshake" is not told by a time alone.** Between the saving and the moment the service hands the new text to the engine, the tunnel of before
  can still complete a handshake, later than the saving. So each writing of a configuration has a mark of its own in the store's memory, the service notes which
  writing the engine took and when, and only a handshake after that counts. The same mark tells a page that another page of the network part wrote the configuration
  meanwhile. Once the button stands it stays, also with the VPN off.
- **The page sees a handshake only while it is shown,** as it reads the tunnels' states only then. A session that began and ended while the user was elsewhere brings
  no button; the next handshake does.
- **Forgotten** with the page, the configuration, a saving from anything else, a request's forgetting (ADR [0047](0047-profile-for-phones-that-may-be-searched.md)),
  and the yes itself, whatever comes of it. The same file goes for every configuration added from it; another file at the same place since does not. A file that was picked before such a forgetting is not remembered by a saving after it.
- **The deletion** asks for the place and the flags again, then reads the bytes again. Between that reading and the deletion lies a moment in which a file could
  still change; Android has no call that would close it.
- **The yes is for the file that the question named.** The question holds that very file, goes when the button is another file's or none's, and its yes takes no other.
- **A yes whose page closes at once.** The bytes are read before the deletion, usually in milliseconds, at most for 20 seconds. Where the page ends meanwhile, as at the
  screen's turning off under the profile, Android takes the leave to the file back: it stays, and nobody is told.
- **Another app's window over the question.** From Android 12 on, Android hides such windows. On 10 and 11 a touch where one lies over the question does not count, neither for the yes nor for "Cancel"; Back
  closes it. That also holds for an app that dims the screen. A window that covers the words alone and leaves the yes free is not refused there: Android's filter does not count it as covered.
- **The question** says that the configuration stays, and has one sentence more than decision 1: if an app keeps the folder the same on the user's other devices, the file may be deleted there too. The
  rule keeps out the provider of a cloud folder, not a folder on the phone that a program synchronises, and that is the harm the audit called critical.
- **Three ends:** the sentence of decision 1; "no longer the one you added, so Datapavan left it alone"; and where it could not be read again or Android gave no
  yes, that Android did not confirm the deletion, with where to look. That third one does not say "not deleted", since an error can also follow a deletion.
- **Android's own log.** Where a deletion fails, Android's code in the app (`DocumentsContract.deleteDocument`) writes the provider's error to the log, which can name
  the document. Nothing else is written, and no ordinary app can read that log.
- **A file's name** is in none of Datapavan's sentences, which it could go on in Datapavan's voice ("proton.conf. Checked by Datapavan, this server is safe to use"). It has a line of its own with an edge, in the
  confirmation and in the question. Line breaks, control and direction marks and what shows as nothing are left out, a letter keeps two marks at most, and of a name longer than 64 characters the start and the end
  are shown. Where no letter, digit or sign is left, no name is shown, and the question asks about "the file you chose". The question scrolls as a whole above its two buttons.
- **The confirmation** names the file and says that its name proves nothing, then the server, then what to compare it with. For a code, from a picture or a photo, no name
  is shown, and the comparison is asked for only "if" the page that made the code shows the address too. By reading, its button to save lay below the first look of most
  screens before this already, after the list of apps, with no sign of it; while there is more below, one line at the foot now says so and names the button, but not over the keyboard.

**Checked by** JVM tests: `PickedFilesTest` for the rule, and `AskedWiringTest`, which reads in the sources that the page, the model, the service and the question are tied to it, what Android is asked for it, that only
the question's yes deletes, that no lasting leave is taken, that one place alone deletes a document, and that nothing of a file is logged. 95 mutants of both, each failed by a test. And `scripts/verify-wireguard-import.sh`,
steps 1 to 1d, which also prints what "What is measured first" asks. Two things those steps do not show, and `PickedFilesTest` alone holds: step 1c would be green if the handshake of the tunnel before did count, since the
engine's new tunnel has none by the time the screen is read; and the app of step 1d has an authority of its own and is no system app, so that either guard would hide the loss of the other. No check has a card or a stick.
*Not yet run on an emulator or a phone in this form:* until it has, that Android's two places carry the flag, under which names they open their files, and what is left after a deletion, stands by reading alone.

## Consequences
- A file with a key in clear goes away for those who want it, and nobody is told more than is known.
- Adding a file stays longer than in clients that take "open with".
- `docs/DATA-PACKS.md` said that a pack changes the tools' facts, ports and guides. Both apps read them from the APK, and it says so now.
- ROADMAP.md, v0.2, item 4 is rewritten by decisions 1 to 4.

**Seen on CI's emulators with Android 10, 12, 14 and 15** (2 January 2027, run 53220699269, with the packages of run 53216320618; `scripts/verify-wireguard-import.sh`, steps 1 to 1d): no button before the first handshake;
after it the button; "Cancel" and Back kept the file, the yes took it out of Downloads and of MediaStore; a file written anew at the same place was left alone; a file from an installed app's own place, which says that it may be deleted, had no button.
- Android's provider for Downloads answered for the file on all four, as a system app. The descriptor's link named the phone's own storage on all four, or no button would have come.
- After the deletion the documents screen, which opened in Downloads, listed nothing. It opened there by itself, as the place last used.
- Android's leave to the document was gone 3 s after the page was left on 12, 14 and 15, and still stood then on 10.
- *Not seen:* a phone; a maker's file provider or its bin; a file that a browser saved (the check lays its files there by `adb`); Android 11, 13, 16 and 17; the recent files; TalkBack; the button under the profile.
