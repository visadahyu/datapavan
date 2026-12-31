# Accessibility

Datapavan is for everyone who carries a phone, and that includes people who are blind or have low vision, people who
need large text or strong contrast, and people who use a keyboard, a switch or their voice instead of touch. This page
says what Datapavan aims for, how it is checked, what is known to fall short, and how to tell us when something does
not work for you.

## What we aim for

- **The website** ([datapavan.org](https://datapavan.org/)): WCAG 2.2, level AA.
- **The apps** (Datapavan Basic and Datapavan Advanced): WCAG 2.2, level AA, read for native apps as W3C's Group Draft
  Note on applying WCAG to mobile applications (WCAG2Mobile) reads it. The European standard EN 301 549 (chapter 11)
  takes WCAG 2.1 AA into software through WCAG2ICT; it reads four criteria differently for software that is
  not a web page (2.4.1 Bypass Blocks, 2.4.5 Multiple Ways, 3.2.3 Consistent Navigation, 3.2.4 Consistent
  Identification). We aim at WCAG 2.2, which asks more.
- **Every language** the apps and the site speak, right-to-left ones included: a screen reader must read Persian and
  Arabic in their own voice and in their own order.

## How it is checked

| What | Where | How |
|---|---|---|
| Datapavan Basic's four destinations, its settings, an app's page and the plan: labels for screen readers, touch targets of 48 dp, the contrast of every text (4.5:1) and of every button that is only an icon (3:1) | CI, every change | `scripts/screenshots.sh` and `scripts/a11y-check.py`, in all eight languages, both pseudo-locales and dark mode; contrast measured on the captured frame as Google's Accessibility Test Framework measures it (its `ContrastSwatch`, ported and tested in `scripts/a11y-check-test.py`) |
| Datapavan Advanced's "Now" and an app's history: the same checks | locally (`scripts/screenshots.sh --now`, which starts a VPN on an emulator) | the same |
| Large text on the same screens of Basic: every text grows at Android's largest font size and display size with bold text | CI (English, Persian), locally (more languages) | the same script's large pass: each text's height compared with its height at the default size; the pictures read by eye, since a text cut off inside a box that grew does not show in the numbers |
| A keyboard's Tab (or a switch, which moves the same focus) reaches every button that Basic's summary and settings first show, in reading order | CI (English, Persian) | the same script's keyboard walk: Tab after Tab, the focused element read from each dump |
| The colours of both themes | CI | `ThemeTest`: every text colour on every ground |
| What TalkBack says on arriving at each screen and item by item, in which language and voice, and each screen's accessibility tree (roles, headings, states, names, each text's language), on 57 screens in each language, 39 on 2026-12-29 and 18 more on 2026-12-30 ([the latest walk](#the-latest-talkback-walk)); every screen of both editions, which ADR 0039's gate 9 asks before Datapavan Advanced's first release: not done for 0.2.1 or 0.2.2, whose notes name the gate; planned for January 2027 | locally, last on 2026-12-30 (below) | `scripts/talkback-walk.sh` on an emulator with TalkBack, with a speech engine and an accessibility service of our own that write down what TalkBack says and what each screen holds; `scripts/talkback-check.py` reads the record |
| Every page of the website: axe-core's WCAG 2.0 to 2.2 A and AA rules, reflow at 320 px, text spacing, text at 200%, a keyboard walk with the contrast of each focus ring, forced colours | locally, before each deployment | `scripts/a11y-site.sh` |
| What the website can be held to without a browser: languages and directions, headings, names, the language list, landmarks, zoom, the colours of both schemes, each language's site map against the pages built, links to the repository's files | CI, every change | `scripts/check-site.py` |
| People who use a screen reader every day, and people who use large text or magnification | asked before Datapavan Advanced's first release; not done for 0.2.1 or 0.2.2, whose notes name the gate; planned for March 2027, which depends on finding the people | the test with real users that gates it ([ADR 0045](decisions/0045-three-editions-of-one-app.md), decision 8) |

Automated checks find only part of what fails: the people who make axe-core count about half of the issues by volume,
and fewer by criterion. That is why the walks and the test with real users are part of the check, not extras.

## What no tool checks, read by hand

Read again when a screen or a page is added or changed:

- **Reaching a page more than one way (2.4.5).** On the site, every page is in the site map of its language, which
  every page's footer links, beside the header's navigation and the footer's own links; the guides are in their own
  index too. `check-site.py` holds each
  map to the pages built. The apps are not a set of web pages, and EN 301 549 does not apply 2.4.5 to software; each
  screen is reached from the bottom bar or from the screen before it, and the plan also from its launcher shortcut.
- **The same thing named the same way (3.2.3, 3.2.4).** The bottom bar's four destinations keep their order and
  names on every screen; "Network" names only Datapavan Advanced's screen and "Data use" only the audit's tab.
- **Help in the same place (3.2.6).** Every page's footer, in the same place, links the accessibility page, which says
  in each language how to tell us when something does not work, and the security report.
- **Orientation (1.3.4).** No screen of either edition is locked to portrait or landscape.
- **Dragging (2.5.7).** Nothing in either edition or on the site needs a drag.
- **Signing in (3.3.8).** Neither edition has an account or a sign-in. There is nothing to remember but
  Datapavan Advanced's own code, if you set one; "Forgot the code" offers only to delete what it protects.
- **Errors in a form (3.3.1 to 3.3.3, 4.1.3).** The text fields are the app search, the 24 digits of a check from a
  second phone and, in Datapavan Advanced, a WireGuard configuration's name, your own resolver and Advanced's own
  code. Digits that do not fit together put their field in the error state, with what to do under it and said to
  screen readers, and the button after it stays off until they fit; a photo of their code can take their place. A
  wrong code is said in words, to screen readers too. When Datapavan's test of your resolver fails, both its fields
  are in Material's error state, which screen readers announce, and the reason is said in words. A configuration's
  name that holds nothing but spaces puts its field in the error state, with the reason under it and said to screen
  readers, and Save stays off until it has one. A configuration file that cannot be read is refused with its line and
  setting in plain words.
- **Titles (2.4.2).** Every screen's title is a heading, so that a screen reader can jump to it, and every screen is
  named for screen readers, which say its name when it opens: the network part's windows by their titles, the audit's
  screens shown in place of another as named panes.
- **Moving and changing content (2.2.2).** The codes that a phone shows to be checked by another change twice a
  second; a button holds one, another goes to the next, and they stand still from the start for whoever turned
  animations off or uses a screen reader. "Now" updates its counts every second; its button stops them and starts them
  again, and a screen reader hears that they stopped. On the network screen, a WireGuard configuration's last
  handshake is said as "within the last 3 minutes" while its session is current (WireGuard renews it every 2 minutes
  while traffic flows and rejects it after 3), and after that as the time it happened: it never counts by the second.
  The site's drawing opens only as it is scrolled into view, and not at all for readers who ask for less motion.
- **Forced colours and Android's contrast setting.** The site keeps its text, borders and drawing visible with forced
  colours (Windows' high contrast). Android 14 and later lets users ask apps for medium or high contrast; Datapavan's
  own colours already pass WCAG AA in both themes, and do not change with that setting yet: a known gap, below.

## The latest TalkBack walk

On 2026-12-30, the screens that no walk had reached (`WALK_ONLY=rest scripts/talkback-walk.sh`), with TalkBack 17.0 at its default
settings on Android 17 (an emulator), with Datapavan Advanced set to English, Persian and Arabic on a phone set to English: 18
screens in each language, 54 in all, some 2,300 utterances. They are "Keep nothing on this phone", off, on, with a code set and with a panic app
connected; the page that sets the code, and the same page after a code that is too short; the lock, after a wrong code, and what it
says to somebody who forgot the code; the apps chosen one by one, with none and with one; the import of a WireGuard configuration
before it is kept; and the questions that Datapavan asks: before the switch goes on, before a panic app is connected, by the
app's request and by hand, before one goes, before a configuration goes, and before everything is wiped.

- **One fault was found and mended:** as the page that sets the code opened, TalkBack first read two items of the page before it. The page now
  says its name as it opens, once TalkBack has ended the item that it was reading. That was in a first run, in English alone; the 54 screens above are of the app as mended.
- **Then no problem on any screen.** Every item has a name, every page a heading, and each question over a page says its title as it opens,
  and "Dialog" before it, but for the one before a panic app is connected by hand, which says the app's name there. Where the panic app
  itself asks, the question is a page of its own.

On 2026-12-29, after 0.3.0's last translations, with TalkBack 17.0 at its default settings on Android 17 (an emulator), with
Datapavan Advanced set to English, Persian and Arabic on a phone set to English: 39 screens in each language, 117 in all, some
7,100 utterances. They are the 27 of 2026-12-05 below; the page on your number and your SIM and the page "If Datapavan is wrong"; the
page on Android's record of last use before its permission, with its steps on a computer, and with the permission; a tool's guide;
with the VPN on, the network screen with a WireGuard configuration, "Now" with its apps, "Microphone", "Cameras" and an app's
history; and the question that Datapavan asks before a shorter time to keep the log deletes days.

- **Nothing was found wrong with the app.** Every item has a name, every page a heading, and each page opened by a tap is said by
  name as it opens. The question says "Dialog" and its title as it opens. The microphone's and cameras' pages were walked with no
  use on them.
- **One thing new under the known gaps:** the summary notification came during the Arabic walk, and TalkBack read its Arabic words with
  the English voice.
- **The walk's own faults, mended:** its service looked for a button in the page as it stood before it scrolled, so that it missed the
  answers of a long question; four Persian pages were first read while the phone was still being looked at, and were walked again; and
  the network screen is longer than the walk's bound was.

On 2026-12-05, after W9 part 4's translations (round B), with TalkBack 17.0 at its default settings on Android 17 (an
emulator), with Datapavan Advanced set to English, Persian and Arabic on a phone set to English: 27 screens in each
language, 81 in all, about 4,470 utterances. The screens: the 18 of the walk of 2026-11-24 below, the phone's identity
page, ADR 0047's question, onboarding's five steps, the setup checklist and the two Quick Settings tiles.

- **The first run found seven screens** in Persian and Arabic whose text was said in the phone's voice: the phone's
  identity page, ADR 0047's question (in the audit and in onboarding's step) and the own-copy page's evidence line.
  Their files used Material's own text rather than their part's, which marks text with the language its strings are
  in; before the translations their strings were English, so nothing showed. The lock screen and the chosen list had
  the same fault and were fixed with them. `scripts/check.sh` now fails on Material's text used anywhere else.
- **The second run, on the fixed build: no problem on any screen.** Every item has a name, every screen a heading,
  and each screen opened by a tap is said by name as it opens. With Datapavan in Persian, 738 utterances of Persian
  text were handed to the speech engine as Persian and 21 as English: screens' names (13), TalkBack's hints for actions
  (6) and the tiles' words (2), which Android takes as plain text (known gaps, below). Arabic was the same, 744 to 21.

On 2026-11-24, with TalkBack 17.0 at its default settings on Android 17 (an emulator), with Datapavan Advanced set to
English, Persian and Arabic on a phone set to English: 18 screens in each language, 54 in all, about 3,450 utterances.
TalkBack stayed on throughout, so what it says on arriving at a screen is part of the record. Each screen was walked
item by item until TalkBack came round to its first items again, except the licences, a list of some hundred parts
alike, walked for its first 80 steps. The screens:

- Datapavan Basic's screens, which Advanced carries: the summary, the apps, phone and data use tabs, the settings and
  their five pages, the strict review, the journal, an app's page, the guided check and the plan;
- the network screen, and "Now", running and paused.

W9 part 2's walk (2026-11-30; `WALK_ONLY=setup scripts/talkback-walk.sh`), with TalkBack at its default settings on the
Android 15 emulator, Datapavan Advanced in English and Persian on a phone set to English: onboarding's five steps (as
"Set up again" opens them), the setup checklist, and the two Quick Settings tiles in SystemUI's panel, 14 screens with
no problem. It found two things, fixed before the record: the tile said "Off, Off" (SystemUI says a toggleable tile's
own state before its state description, which repeated the subtitle; the description now holds only what the subtitle
adds), and the translated words these screens borrow were said without their language (they now go through the
network part's own text). Onboarding's own strings were in English then; W9 part 4's round B translated them, and the
walk of 2026-12-05 above heard them in Persian and Arabic.

Not walked yet:

- the SIM's card over the list of apps that the phone's own software installed;
- an app's days compared, which needs a log of several days;
- the widget, which stands on the launcher;
- "Microphone" and "Cameras" with a use on them;
- the questions before another VPN's place is taken, before a stop while Android blocks connections without a VPN, and before an app's proxy or a tool's
  own connections are logged;
- three pages of the lock: the one in every network screen's place after a wipe while the VPN runs, the one after the code's key was lost, and the one that
  asks for a code first;
- any screen with the phone itself set to Persian or Arabic.

What the walk found:

- **Every item has a name.** TalkBack called nothing "unlabelled" on any screen in any language.
- **Roles and states are said.**
  - Buttons are said as buttons, and tabs as tabs with their number ("Tab, 2 of 4").
  - Choices are said as radio buttons, selected or not.
  - The app's page's sections are said as headings that are expanded or collapsed.
  - The search field is said as an edit box.
  - Every screen has headings: 80 in all.
- **Each screen is said by name as it opens:** the window's title, or the pane's name for the audit's screens shown in
  place of another.
- **Datapavan's text is read in its own language.** With Datapavan in Persian, 552 utterances of Persian text were
  handed to the speech engine as Persian and 17 as English. Those 17 were screens' names (11) and TalkBack's hints for
  actions (6), which Android takes as plain text: a known gap, below. Arabic was the same, 552 to 17. Before part 2 of
  this work, every one went as English.
- **Fixed on the way:**
  - screen titles that were not headings;
  - screens without a name;
  - "open" and "closed" in Datapavan's words rather than TalkBack's own;
  - tappable cards without a role;
  - a resolver's "Its privacy policy" button that did not say whose policy it was.
- **The order** goes down each screen, and along the bottom bar in its tabs' order. In long lists TalkBack leaves the
  list for the bottom bar before it scrolls on, then comes back; we have not found what in Compose's lists or in
  TalkBack does this.

## Known gaps

- **The voice for the app's language, in part.** Datapavan marks its own text with the language its strings are in
  (each translation names its language), so that TalkBack reads Persian with a Persian voice on a phone set to
  English, as the walk shows; each language's name in the language list is marked with that language. Left unmarked
  on purpose, to come in the phone's voice: app names on their own, licences, fingerprints, and the names and labels
  that stand inside a sentence (an app's name, one of Android's labels), which are usually in the phone's language.
  What is left:
  - TalkBack can switch only to a voice your speech engine has: Google's own engine has no Persian voice, and then
    TalkBack reads with the phone's voice, as before. To hear Persian or Arabic, use a speech engine that has the
    language, such as eSpeak NG, or set the phone's language to the one you read Datapavan in.
  - A screen's name, said as it opens, and the name of an action in TalkBack's hint ("Double-tap to …") cannot be
    marked: Android takes them as plain text. So they come in the phone's voice.
  - In the language list, each language's name carries its own language, but TalkBack 17 reads a choice row in the
    app's language, so "Русский" is read with the app's voice. We have not found a way around it from the app's side.
  - TalkBack's own words ("Button", "Double-tap to activate") are always in the phone's language.
  - Datapavan's two Quick Settings tiles give their label, state and subtitle in Datapavan's language, but SystemUI
    says them as plain text, so they come in the phone's voice (the walk of 2026-12-05). So do the words of a notification
    that TalkBack reads as it comes (the walk of 2026-12-29).
- **Android's contrast setting.** Android 14 and later lets users ask apps for medium or high contrast. Datapavan's
  colours pass WCAG AA in both themes, but do not yet change with that setting.
- **The keyboard in the apps:** the walk checks that Tab reaches every button in order, not how visible the focus is
  (Material's own focus tint, which no check measures yet, 2.4.7), and not the arrow keys.
- **The walk does not reach every screen yet:** what is left stands under "Not walked yet", above. Gate 9 of ADR 0039 asks for them before Datapavan Advanced's first release; 0.2.1 and 0.2.2 do not have them, and their notes say so. The walk of every screen is planned for January 2027.
- **No independent audit yet.** The checks above are the project's own and automated tools' own. A review by
  people who use assistive technology every day comes with Datapavan Advanced's test with real users; a professional
  accessibility audit is not planned yet.

## Tell us

If something in Datapavan or on its website does not work with your screen reader, your keyboard, your text size or
your colours, please tell us: open an issue on [GitHub](https://github.com/visadahyu/datapavan/issues), or write to the
address in [SECURITY.md](../SECURITY.md) if you would rather not post in public. Please say which phone, which Android
version, which screen reader and which voice (speech engine) you use: Persian and Arabic voices often come from other
engines than Google's, and they behave differently.
