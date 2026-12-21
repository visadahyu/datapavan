# 0063. The website's news: what becomes an item, how often, how it is corrected, and how it is shown

- Status: Accepted (by the maintainer on 2026-12-19, for the cadence and the catch-up below); amended 2026-12-21 at the maintainer's request, a page for each item, categories and search ("Amendments")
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

## Amendments

**Accepted 2026-12-21 by the maintainer**, who asked for it after that day's review of the site for search engines had
proposed a page for each item (`research/2026-11-site-seo/REPORT.md` in the strategy repository, "SEO review
2026-12-21", action 1): «بخش اخبار را مفصل تر کن / صفحه ی جدا برای هر خبر ساخته شود / و در بالای اخبار قابلیت فیلتر دستته بندی پیش فرض خود ما و جستجو هم باشد»
(make the news section more detailed; build a separate page for each item; and at the top of the news, a filter by our
own default categories, and search). For search he chose, the same day, "a small script on our own site" (point 4).
This amendment was drafted with AI help.

1. **A page for each item, in each of its languages** (`/news/<item>/`, `/<lang>/news/<item>/`), named by the item's
   file. It has its own title (the item's), its own description (the start of `what`), one canonical address, its
   translations as alternates with English as `x-default`, a line in the sitemap with the date its content last
   changed (`scripts/lastmod.py`), a line in `llms.txt`, and a link back to the list. Its schema.org data, as
   microdata like the rest of the site, is a `NewsArticle` that says only what the page says: the headline, the date
   published, the date modified once a correction has a date (`corrected` in the front matter), the language, the
   categories as its sections, and the project as publisher (the `Organization` the maintainer accepted for the site on
   2026-11-26: its name, address and mark). No author is named, since none is shown. The list keeps every item, newest
   first, each with its title, date, categories and a short summary (the first sentence of `what`), and each linking to
   its page; an item's place on the list keeps the anchor it had (`/news/#<item>`), so that old links still land, one
   link away from the page.
2. **Seven categories of the project's own, fixed,** each item in one to three of them, the same in every language:
   `spyware` (spyware and state surveillance), `malware`, `flaws` (flaws and updates), `data` (data, ads and
   trackers), `vpns` (VPNs and circumvention tools), `law` (laws, rulings and fines) and `own-findings` (Datapavan's
   own findings, [ADR 0064](0064-findings-in-other-makers-apps.md)). The keys stay in English; the names, in the
   site's eight languages, are in `site/data/text` and are reviewed under ADR 0030 like every other word of the site.
   At the top of the list a filter shows "All" first and then the seven, each a link to a page of its own in each
   language (`/news/category/<key>/`) that lists only its items, the current one marked for screen readers too
   (`aria-current`). A category page has its own title and description, a canonical address of its own, its
   translations, and a line in the sitemap: it is a list a reader can land on from a search for the subject. The
   filter is plain links: it works with no script. A new category is a decision, not an edit.
3. **A longer item** (the "more detailed" part). Decision 3 still holds for the lead: `what`, `why`, `disputed` and the
   two sources stay in the front matter, and the list's summary and the page's description come from them. Below the
   front matter an item may carry a body in Markdown, which its page shows after the lead, with these sections in this
   order: background; what happened (the details and the dates); who is affected (platforms, versions, apps, places);
   what a person can do (only what the sources support); what is disputed or not known; and the sources, all of them,
   the primary first and the front matter's two first. About 400 to 700 words in English is the guide. The body is
   held to decisions 2, 3 and 5 as the lead is: no stronger than the sources, never that Datapavan would have prevented
   or detected anything, and translated and reviewed before it is published in any language. An item without a body
   shows its lead and its two sources, as before.
4. **Search, a small script on the site's own server, on the news lists only.** A box above the list, beside the
   filter, finds items by their words in the language of the page. It is a narrow exception to the site's rule of no
   script ([site/README.md](../../site/README.md)), and these are its limits: the project's own code, a few kilobytes,
   with no library and nothing from another server; loaded, deferred, only on the news list and the category pages of
   each language, with a Subresource Integrity hash on its tag; and the site works the same without it, since the box
   stays hidden unless the script runs and the filter is plain links. The index of each language (each item's address,
   title, date, categories, summary and text) is a file the build makes beside the list, fetched from the same server
   only when the reader first focuses the box or types in it, never on load, so a first load costs what it did. Matching
   happens in the browser, ignoring case and accents; in Persian and Arabic, ي and ی, and ك and ک, count as one letter,
   and diacritics and the zero-width non-joiner are ignored; Chinese is matched as a substring. The results are links
   to the items' pages, their number announced to screen readers. The query never leaves the browser: it is in no
   request and no address, nothing is stored (no cookie, no local storage), and nothing is counted. The server's
   Content-Security-Policy allows scripts and fetches from the site itself on the news paths only
   (`server/news-search-csp.sh` and `site.sh` in the strategy repository); every other page keeps the policy that
   allows no script. `scripts/check-site.py` allows exactly this file, by its hash, on exactly these pages, and counts
   it in their first load; any other script anywhere still fails.
