# 0064. Findings in other makers' apps: who is told, and when they are published

- Status: Accepted (by the maintainer on 2026-12-19)
- Date: 2026-12-19
- Decided by: the maintainer, 2026-12-06 (a maker in good faith is told first; an actor that harms on purpose is never
  told, the store and those who can protect users are) and 2026-12-19: the project's own findings are published once
  the maker has answered or the deadline has passed, and private only while an answer is awaited; no legal advice is
  sought first; and the split below, which the maintainer accepted after proposing that apps of states that restrict
  or steal be published without telling their makers, and hearing that the test is whom the maker serves and who early
  publication hurts, not the country. This record was drafted with AI help.
- Builds on: ADR [0048](0048-lab-probe-of-android-gaps.md) (decision 4, for flaws in the platform) and ADR
  [0063](0063-the-websites-news.md) (decision 4, the website's news), which this record completes for other makers'
  apps.

## Context

Datapavan studies how Android apps behave. Its lab and its readings of public source find things in other makers'
apps: what an app collects and where it sends it, and sometimes a security flaw that anyone could use against the
app's users. ADR 0048 says how the project handles flaws in Android itself. Nothing public said how it handles the
rest, so the project's findings about other apps stayed unpublished, even when nothing was left to wait for.

## Decision

1. **An app's own behaviour** (what it collects, where it sends it, what it checks on the phone) is published
   directly, whoever the maker is. Publishing it first hurts no user: no one else can use it against them.
2. **A security flaw that others could use against an app's users,** in the app of a maker acting in good faith, is
   told to the maker first, privately, with the evidence, the version and a date. It is published the day the maker
   answers or 45 days after the report, whichever comes first, with the answer quoted. A maker who answers that a fix
   is in progress and asks for the rest of the time is given it, if the maintainer agrees.
3. **An app run by a state, or under its control, and the surveillance industry** (spyware vendors and their
   intermediaries) are never told in advance: telling them only lets them change how they work before users learn
   what they did. The evidence is frozen first (version, file hash, date, method), then published, and the store is
   told where its policy is broken. Where a maker comes from is a signal, never the test: many makers of the tools
   that people use against censorship live in the same countries as the states they work against, and their users
   are the ones a flaw exposes.
4. **An app whose owner cannot be identified and that shows signs of harming on purpose** goes to the store and to
   its users, with guidance, not to its maker.
5. **What is published:** the facts, with the version and the method; guidance for the app's users (what it does and
   does not do, what to do now); never exploit code, and never a label for a person. A finding confirmed in source is
   checked again in the latest source before it is reported; one seen in the lab names the version tested.
6. **Where it is published:** a findings page in this repository for each case, and an item in the website's news
   under ADR 0063, whose decision 4 now refers here. [SECURITY.md](../../SECURITY.md) says this in short, for makers.

## Consequences

- Makers acting in good faith get a private report and a short, fixed time; the project's users and theirs learn
  within weeks, not never.
- An app's behaviour and a state-linked app's flaws reach users without a warning to those who chose them.
- The judgement in decisions 3 and 4 is written down before any contact, from the evidence; in doubt, the maintainer
  decides and no one is contacted.
