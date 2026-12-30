# 0068. Asking an app's maker what was sent: one letter, which the user sends

- Status: Accepted (by the maintainer on 2026-12-30, «بله، بساز», "yes, build it"). The first record of the milestone "Report" (DESIGN §5, v0.4), for a release after 0.3.0.
- Date: 2026-12-30
- Decided by: the maintainer, on a draft audited once by another reader (3 critical, 10 major and 6 minor findings, all taken in). This record was drafted with AI help.
- Builds on: ADRs [0016](0016-no-user-data.md) (nothing goes out unless the user sends it), [0020](0020-same-company-trackers.md), [0037](0037-connection-log-storage.md) (the log),
  [0046](0046-live-activity.md) (how a destination is told to be a tracker's), [0047](0047-profile-for-phones-that-may-be-searched.md), [0015](0015-dataset-licences.md) and [0030](0030-more-languages-reviewed-by-independent-models.md).

## Context

Datapavan Advanced shows which trackers an app contacts. The GDPR gives people in the EU and the EEA the right to ask what was done with their data (Article 15), and the answer has to name who received it (Court of Justice, C-154/21, 12 January 2023).
Tools for such letters exist. datarequests.org has the best ones and does not see the phone. TrackerControl sees the phone and has a letter to an app's maker, which names none of the companies it saw. None that was looked at joins the two.

Two things were found that decide the shape:

- **A tracking company finds a person only by the identifier it filed the data under,** on Android mostly the advertising ID. Whoever sends that ID from a mailbox gives a nameless trail an address, for good. Nobody has measured what such letters bring.
- **The answer can harm more than the letter.** In the one well-documented case (NRK, 2020) it was 75,406 records of where a person had been, sent to their mailbox.

## Decision

### 1. One letter, to the app's maker, about one app

From an app's page in Advanced: "Ask the maker what was sent". It names what Datapavan saw the app contact, and asks for each: which data, for what purpose, and for whom. The maker chooses the code that is built in, and answers for what that code collects and sends: so the Court on a website that
had built in another's button (C-40/17). To carry that over to an app is this project's reading; a lawyer looks at it before a release.

**The names** are those of the public list of trackers (εxodus), as "Now" and the history show them, and the company's where our own table of owners has it. *The draft had the owners' table alone; it knows the company of 17 of the list's 432 trackers, and a letter by it would have been empty for nearly every app.* The letter says whose list it is. What tracker blocking or the user's own
limit refused is not among them, nor a server of the maker's own group: the app did not reach the first, and the second is no recipient.

**From where:** the days that the connection log keeps, and what "Now" has in memory. The page says which. Where nothing is found, it says so and offers no letter.

### 2. No letter to a tracking company, and no advertising ID

Not in this version, not behind a switch, and Datapavan does not read the ID. The page "What came back?" names datarequests.org for whoever wants one, with what it costs. If such a letter is wanted here one day, a study comes first: 10 to 15 companies, the project's own phones, three months.

### 3. What it costs is said before the letter shows

That the letter stays in the mail app and the answer comes to the same mailbox, and whether somebody else reads it; that the maker learns that this mail address uses the app; that the law is that of the EU and the EEA; and that nobody knows how often makers answer. The letter shows only after a tap on that page.

### 4. The letter

A complete request under Article 15, short and friendly, since a maker can be one person. "Contacted", never "this company has". It asks what identifier is needed and how to find it, and not to be asked for an identity card. It never holds a time, a server's name, the log, another app, an identifier, a claim for money, a threat or the name Datapavan. It stands
whole on the screen, and every word can be changed.

It is in English. A letter in another language is added where somebody who knows the law's words in it has read it. The text is in the data pack (`data/letters`), dated, since the law is being changed (the Commission's Digital Omnibus of 19 November 2025), and so that a word can be mended without a release.

### 5. Datapavan sends nothing and looks nothing up

"Open your mail app", with no address in it, or "Copy the letter". The user finds the address on the app's page in the store, which one button opens, or in its privacy policy.

### 6. "What came back?"

A page that is always there and knows nothing of any letter: no answer after a month; they cannot find you; they want an identity card; they answered. With the list of the authorities.

### 7. Nothing is kept

No copy of the letter, no list of whom the user wrote to, no date: what is typed is gone with the screen. That is so of Datapavan alone, and the page says that the mail app keeps its own. Under "Keep nothing on this phone" the button is not there.

## Before it goes out

- The articles and both judgments read at their official sources, word by word, and the studies on how makers answer read again.
- A lawyer for data protection reads the letter; somebody who supports people watched at home reads the page before it and "What came back?".
- Five people try it: whether it is understood. Whether it works is not known, and the page says so.

## Consequences

- A user can ask with the facts of their own phone in the letter, and with the price known.
- **Accepted:** makers may not answer, or say that they cannot find the person; an app that hides its destinations is not asked about them; the names are those of a public list, which can be wrong about a server.
