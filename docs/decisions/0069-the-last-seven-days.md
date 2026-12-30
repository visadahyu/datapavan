# 0069. The last seven days: a page that says first what it did not see

- Status: Accepted (by the maintainer on 2026-12-30, «بله، بساز», "yes, build it"). The second record of the milestone "Report" (DESIGN §5, v0.4), for a release after 0.3.0.
- Date: 2026-12-30
- Decided by: the maintainer, on a draft audited once by another reader (3 critical, 11 major and 9 minor findings, all taken in). The build was reviewed once by a reader who had not built it (8 major and 14 minor findings); the words below are as mended. This record was drafted with AI help.
- Builds on: ADRs [0025](0025-guided-check-and-traffic-facts.md) (facts, no rank), [0037](0037-connection-log-storage.md) (the log and its days' sums), [0046](0046-live-activity.md) (what may be shown, and where), [0047](0047-profile-for-phones-that-may-be-searched.md),
  [0060](0060-sensor-log-and-the-usb-grant.md), [0061](0061-traffic-shapes-and-the-destination-split.md) (states, kinds of destination, marks) and [0068](0068-asking-an-apps-maker-what-was-sent.md).

## Context

ROADMAP promised a weekly report in plain words, as PDF or JSON. "Now" tells of the last minutes and an app's page of one app; whoever opens neither learns nothing of their week.

Such reports exist: /e/OS has one each Sunday, with a notification, a button to share it and a "wall of shame"; Apple's App Privacy Report covers seven days; Lockdown counts blocked connections each week. None that was looked at says for how many hours it saw nothing, or joins whether the user was using the app, what kind of place it
sent to, and what is different from before. In the closest study ([NDSS 2025](https://www.ndss-symposium.org/ndss-paper/transparency-or-information-overload-evaluating-users-comprehension-and-perceptions-of-the-ios-app-privacy-report/), 20 people on Apple's report) sensor access was understood and network activity was not.

Three things found in the audit decide the shape:

- **A list of apps can calm somebody who is being watched.** A spying app with one server of its own stands on no tracker list and sends little.
- **"In the background" is not all that is sent while an app is not used.** A recorder, a photo backup or a messenger commonly runs with a notification, and that is another state.
- **A file of the week is worth more to whoever holds the phone than to its owner:** it is a list of their apps and habits, which a wipe does not reach.

## Decision

### 1. A page, and nothing outside it

"The last seven days", opened from "Now" alone, behind Advanced's own lock and with the screen protected. It is made when it is opened, from the sums of the days that the log keeps already (ADR 0037, decision 1), and held no longer than they are (at a screen-off it goes). Nothing new is stored, nothing is sent. No notice, no file.

### 2. The seven days that are over, with a log of 30 days

Not today, and not a calendar's week. Only where the log keeps 30 days: the hours in which Datapavan could see are written only then, and a week without them would look clean where nobody looked. With fewer days, one sentence says so, with the way to the setting, what it costs, and no advice.

### 3. What it says, in this order

1. **What Datapavan could see:** for how many of the hours at least, first and in the size of the rest. By name, the apps outside the VPN now and those whose destinations are not kept.
2. **What is new:** the days that ADR 0061's own rule marks, by the same function as on the app's page, each opening that day; and the apps installed in these days that sent anything while not on the screen, to any destination, tools among them. No second rule for "new": two would contradict each other.
3. **"Apps that sent while not on your screen",** and not "while you were not using them": a call, music or a map can be in use with the screen off. Each app in the order of the alphabet, five and then "Show all". In the background, and while its notification could show, each named, with the bytes of the state as a whole and the kinds of destination with the number of days. Kinds' bytes are never told beside each other: a tracker of several kinds counts under each. What only
   may have gone to a kind is said as that; of what was sent with a notification the sums do not hold it, and the page says so. Browsers stand apart, since what they send is what the websites ask for; circumvention tools by their names alone, since they carry other apps' traffic.
4. **Under it, always:** that this is not a check for spying apps, and how many more apps sent something without being listed.

No order by number, no score and no colour. No tracker's name: the app's page has them. Nothing of the microphone and the cameras: beside what an app sent, a reader would make the sentence that ADR 0061 (decision 3a) took out.

### 4. One step under each app: its page

There stand blocking and the letter to its maker. Where an app is new, the page says before that: whoever put it there may notice, and whom to talk to first.

### 5. Under "Keep nothing on this phone" it is not there

Its row "Exports the user starts" in ADR 0047 waits for a file, which this record does not make.

## Before it goes out

About five people try it, with this among the tasks: "Would this page tell you if somebody had put a spying app on this phone?" The right answer is no. Unless most say so, it does not ship.

## Consequences

- Whoever keeps 30 days can see their week in one page, and what was not seen comes first.
- **Accepted:** with 7 days kept there is no week, though six days are there; to give them one, the hours would have to be written then too. Looked at again once the page was tried.
- **Accepted:** the marks judge what was sent in the background alone. A recorder that always shows a notification stands in the third part and never in the second.
- **Accepted:** two apps that share a number count from the first one's installation; and what an open connection sent just before midnight can be missing for a quarter of an hour.
- **Later, each by a decision of its own:** a file, HTML before JSON, after somebody who supports people watched at home has read what it gives away; a PDF only if it is asked for (Android's own class writes no headings, no language and, as far as its code shows, no text that a screen reader can say in Persian or Arabic); a notice, which needs ADRs 0025, 0046 and 0060 changed first.
