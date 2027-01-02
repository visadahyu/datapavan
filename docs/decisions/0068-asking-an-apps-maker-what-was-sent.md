# 0068. Asking an app's maker what was sent: one letter, which the user sends

- Status: Accepted (by the maintainer on 2026-12-30, «بله، بساز», "yes, build it"). The first record of the milestone "Report" (DESIGN §5, v0.4), for a release after 0.3.0.
- Date: 2026-12-30
- Decided by: the maintainer, on a draft audited once by another reader (3 critical, 10 major and 6 minor findings, all taken in). The build was reviewed once by a reader who had not built it (11 major and 10 minor findings); what that changed here stands
  under "After the review". This record was drafted with AI help.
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

**Only what is sure:** a connection counts where an answer came back, and by the name that the app itself gave. A DNS answer's name for an address can be from another app's lookup; the history shows it to the user beside the app's own, and a letter would claim it to a maker. So the letter can name fewer trackers than the history, and the page says so. Three signatures of the list are left out of the letter, since they name one product and match much more: every host under google.com is "Google Ads" by one, signing in and maps among them, and Microsoft's sign-in and the management of its customers' servers are "Mobile Engagement" by the others (found on 2026-12-30,
after the review; the third on 2027-01-02, when "Now" and the history began to tell such an address as what it is: ADR 0046, decision 2 (d)).

**For which apps:** not for a browser nor for a circumvention tool. What they contact is what the user's websites and other apps asked for, and their makers do not choose it.

**From where:** the days that the connection log keeps, and what "Now" has in memory. The page says which, which days could not be opened, and that some connections went where Datapavan does not know. Where nothing is found, it says so and offers no letter; where it could not look, it says that instead.

### 2. No letter to a tracking company, and no advertising ID

Not in this version, not behind a switch, and Datapavan does not read the ID. The page "What came back?" names datarequests.org for whoever wants one, with what it costs. If such a letter is wanted here one day, a study comes first: 10 to 15 companies, the project's own phones, three months.

### 3. What it costs is said before the letter shows

That the letter stays in the mail app, as a draft even where it is never sent, and the answer comes to the same mailbox, and whether somebody else reads it; that the maker learns that this mail address uses the app, and may tell whoever else put the app on the phone (added on 30 December, when all the words were read together); that the law is that of the EU and the EEA; and that many makers do not answer, or not in full
([Kröger, Lindemann and Herrmann, 2020](https://fis.uni-bamberg.de/handle/uniba/48691): 225 apps in three rounds from 2015 to 2019, 19 to 26 % silent or not to be reached, 15 to 53 % of the requests fulfilled). The letter shows only after a tap on that page.

### 4. The letter

A complete request under Article 15, short and friendly, since a maker can be one person: whether data is processed at all, a copy, and all that the article's first two paragraphs list. "Contacted", never "this company has". It asks what identifier is needed and how to find it, what else than an identity card would do,
and not to have places put into an e-mail. The subject does not name the app, since a subject shows in lists and notifications. The letter never holds a time, a server's name, the log, another app, an identifier, a claim for money, a threat or the name Datapavan. It stands
whole on the screen, and every word can be changed, the subject's too.

It is in English. A letter in another language is added where somebody who knows the law's words in it has read it. The text is in the data pack (`data/letters`), dated, since the law is being changed (the Commission's Digital Omnibus of 19 November 2025), and so that a word can be mended without a release.

### 5. Datapavan sends nothing and looks nothing up

"Open your mail app", with no address in it, or "Copy the letter". The user finds the address on the app's page in the store, which one button opens, or in its privacy policy. Both open in a task of their own: in Datapavan's, the letter would show in its picture among the recent apps, and behind its icon before its lock.

**What the maker says on Google Play** (added on 2026-12-30, «بله، چهار جمله», "yes, four sentences"). Beside that button the page tells of the part "Data safety": that it is the maker's own statement, that Google's review does not check whether it is complete, that "no data collected" is worth a question in the letter, and that "no data shared" can be right, since Google's rules
leave out services that work for the maker alone and what the user agreed to. A page that sets the label beside what was seen was drafted and given up after its audit: Datapavan sees a contact and never what was in it, and in the study that measured both (datarequests.org, 2022) contact alone showed some 6 % of apps with an undeclared purpose where contents showed over a
quarter. Such a page would have called most wrong labels right. Nothing of the label is fetched, and no address of its own is opened (ADR 0015).

### 6. "What came back?"

A page that is always there and knows nothing of any letter: no answer after a month; they cannot find you; they want an identity card; they answered. With the list of the authorities.

### 7. Nothing is kept

No copy of the letter, no list of whom the user wrote to, no date: what is typed is gone with the screen. That is so of Datapavan alone, and the page says that the mail app keeps its own. Under "Keep nothing on this phone" the button is not there.

## After the review

The first build named trackers by any name that the history shows, counted connections that failed, offered the letter for browsers, and said that nobody knows how often makers answer. The review of 2026-12-30 found each of these untrue or harmful in a case that can be shown; the decisions above are as mended.

## Before it goes out

- The articles and both judgments read at their official sources, word by word, and the studies on how makers answer read again.
- A lawyer for data protection reads the letter; somebody who supports people watched at home reads the page before it and "What came back?".
- Five people try it: whether it is understood. Among the tasks: "The store says 'no data collected', and Datapavan names two trackers. Did the maker lie?" The right answer is "I cannot know; I can ask." Unless most say so, the last two of the four sentences on Google Play go. How makers answer this letter is not known.
- Tried on a phone with several mail apps: whether each takes the subject and the text, and what it keeps as a draft.

## Consequences

- A user can ask with the facts of their own phone in the letter, and with the price known.
- **Accepted:** makers may not answer, or say that they cannot find the person; an app that hides its destinations is not asked about them; the names are those of a public list, which can be wrong about a server.
