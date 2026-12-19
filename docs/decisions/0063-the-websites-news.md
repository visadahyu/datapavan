# 0063. The website's news: what becomes an item, how often, and how it is corrected

- Status: Accepted (by the maintainer on 2026-12-19, for the cadence and the catch-up below)
- Date: 2026-12-19
- Decided by: the maintainer, 2026-12-19, after asking why the news list had not changed since it was made on
  2026-11-06: every relevant item since 2026-11-06 goes on the site, and the list is updated two or three times a week
  from then on. The selection and correction rules below write down what the first 21 items already followed (their
  making, 2026-11-06, and [site/README.md](../../site/README.md)); nothing in them is new except that they are written.
  This record was drafted with AI help.
- Builds on: ADRs [0030](0030-more-languages-reviewed-by-independent-models.md) (translations reviewed by independent
  models) and [0048](0048-lab-probe-of-android-gaps.md) (decision 4: a weakness found in another maker's app goes to
  that maker first).

## Context

datapavan.org has carried a news list since 2026-11-06: 21 items in eight languages, each with what happened, why it
matters to a person with a phone, two sources and a line on what is disputed. No rule said which events become items
or how often, so the list stood still while the project's own reading of the field went on every week: the weekly
intake of the field's feeds fills a private register of incidents and advisories, and none of it reached the site.

## Decision

1. **Cadence.** The list is updated two or three times a week. An update adds the items that meet decision 2 from
   the weekly intake and from the reading in between. A week whose events give nothing that meets decision 2 adds
   nothing: no item is written to fill a slot, and the project's record says the week was quiet.
2. **What becomes an item.** An event the project's register holds as confirmed, whose primary source a person (or
   the model writing the item) has opened and read, and which changes what a reader can do or should know about their
   phone, its apps, its messengers, VPNs or the data that leaves them. A disputed event becomes an item only when the
   item says plainly what is disputed and by whom. Pure blocking events, market news and law with no effect on a phone
   stay out. The selection is global: facts about one country are fine, a country frame is not.
3. **What an item carries.** Two sources, the primary first; what happened and why it matters, in the project's own
   words and no stronger than the sources; a `disputed` line with the named party's public answer, or the open doubt,
   or that none was found. An item may say what Datapavan shows or cannot show about such an event. It never says that
   Datapavan would have prevented or detected it.
4. **Findings about other makers' apps** become items as [ADR 0064](0064-findings-in-other-makers-apps.md) says:
   an app's own behaviour, and a state-linked app's, at once; a flaw a good-faith maker was told about, once the maker
   has answered or 45 days have passed. A live endpoint of a circumvention tool, and the people behind findings on
   state-linked tools, never become items.
5. **Languages and review.** Every item is written in English and translated into the site's seven other languages
   before it is published in any of them. Its facts and its translations are checked under ADR 0030: one model writes,
   two other models review alone, a fresh model settles each finding against the English and the sources.
6. **Corrections.** A wrong item is corrected in place, with a dated note at its foot. A dispute goes through
   [data/CORRECTIONS.md](../../data/CORRECTIONS.md), as for the data lists. An item whose facts can move (a verdict
   under appeal, an attribution contested) is read again six months after it was published.
7. **The catch-up of 2026-12-19.** The events from 2026-11-06 to the day of this record that meet decision 2 are
   added in one update, dated each by its primary source.

## Consequences

- The site's news follows the field within days, in eight languages, with the evidence each item rests on.
- Each update costs a writing pass, two reviews and a settling pass per language set, and a deployment; the cadence is
  bounded by what passes decision 2, not by a quota.
- Not done, and why: a reply sought from each named party before publication, which careful newsrooms do, is not
  part of this rule; the items carry the party's public answer instead. It would add days to each item for a
  project without staff; it can be added later.
