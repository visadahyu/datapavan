# The website

datapavan.org is built from here into `../docs/site`, which is what gets deployed. `scripts/build-site.sh` fetches a
pinned [Hugo](https://gohugo.io) by its hash and builds; with `--check`, which `scripts/check.sh` runs, it fails if the
two differ. Nothing runs on the server: the output is plain files. A release's signed files are not built with the site or
kept in Git: they go to `download/` on the server beside it, and `hugo.toml` names each edition's current APK, its hash,
size and fingerprint; Datapavan Advanced's download shows once `advanced_apk` is set, at its first release.

- `data/text/<lang>.json`: every word of the main page, one file per language, all with the shape of `en.json`.
- `content/news/`: one file per item and language, each with a page of its own (`/news/<item>/`, `/<lang>/news/<item>/`,
  `layouts/news/page.html`). The shape of an item is below, under "News".
- `content/categories/`: the news's categories' pages, written by the build from `data/text` (`news_cat`,
  `news_cat_desc`) in the order of `hugo.toml`'s `news_categories`; served at `/news/category/<key>/`.
- `content/privacy/`: written by the build from `PRIVACY.md`, which stays the one source.
- `content/your-number/`: "Your number and your SIM" (ADR 0050, decision 3), written by the build
  (`scripts/number-page.py`) from the app's strings and the table of sources in `docs/YOUR-NUMBER.md`, so that the app and
  the site say the same, in each language. Its description and "Sources:" are `number` in `data/text`.
- `content/genuine-vpn/`: "Is this VPN app genuine?" (ADR 0018, amended 2026-12-23), written by the build
  (`scripts/genuine-page.py`) from `data/app-signers/`, the data the app compares with; its rows go to
  `data/signers.json`, its words are `genuine` in `data/text`, its layout `layouts/genuine.html`.
- `content/learn/`: "Guides", the menu's list of the pages for people's questions, written by the build; its words are
  `learn_title`, `desc_learn` and `learn_tools` in `data/text`, its layout `layouts/learn.html`. Each page stands in it by its
  own title and description.
- `content/compare/` and `content/what-apps-send/`: two pages for questions people ask, written by hand in each language.
  The comparison names other makers' tools, so each of its cells rests on that maker's own source, linked, and the page
  gives the day they were read: read them again when a tool changes, and at least every six months. **Both pages are brought
  to each new release of Datapavan, always** (the maintainer, 2026-12-23): `docs/RELEASE.md`, step 8, says what to read, and
  `scripts/check-truth.py` fails while the comparison's last row names another version than the website offers.
- `layouts/`, `assets/style.css`: the pages. The drawing is `layouts/_partials/drawing-*.html`.
- `static/`: fonts under the SIL Open Font License 1.1 (`static/fonts/LICENSES.txt`), images, `security.txt`. Chinese uses
  the phone's own fonts. `static/images` comes from `scripts/store-images.sh`, except the link-preview card
  (`images/card.png`), which `scripts/site-images.sh` draws from the mark and the name, as it draws the raster icons
  beside `static/favicon.svg` (`favicon.ico`, `favicon-192.png`, `apple-touch-icon.png`).
- `assets/script-*.css`: each script's web fonts, and after each, fallback faces on the reader's own fonts (Roboto,
  Arial, Arial Narrow, Noto Naskh Arabic) set to its width and height, so that its arrival moves nothing (layout
  shift). `scripts/font-fallbacks.mjs` measures them in Chrome on the site's own words and writes them; run it again
  after changing a web font or the widths and weights the stylesheet uses. Roboto, Android's, is measured from a
  file of it where the computer has none (`--file Roboto=regular.ttf,bold.ttf`).

The rules, which `scripts/check-site.py` enforces: no script, but for one narrow exception, the news's search (below);
nothing from another server, about 200 KB or less on a first load before images, and no broken link inside the site, nor one that names `index.html`: a link by the site's full
address (`https://datapavan.org/...`) or from its root counts as inside it. Anything meant to be read is text, so that a browser without web
fonts or SVG loses only the look.

News items state facts their sources state, in our own words, and link out. They load nothing from the source's server, and
they never say Datapavan would have prevented or detected anything. The sample app on the main page is marked as sample data.

## News

What becomes an item, how often, and how it is corrected is [ADR 0063](../docs/decisions/0063-the-websites-news.md);
its amendment of 2026-12-21 is how the news is shown.

- **An item** is one file per language, `content/news/<item>.<lang>.md`, the same name in each. Its front matter:
  `title`, `date` (the primary source's), `categories` (below), and under `params` the lead: `what` (what happened),
  `why` (why it matters to a person with a phone), `disputed` (the named party's public answer, the open doubt, or that
  none was found), `source` and `link` (the primary source), `source2` and `link2`. A headline wider than 60 letters (30
  Chinese characters), which search results cut, needs `head` under `params` too: the same in at most 60, for the page's
  `<title>` alone, its subject's name first, and no surer than the headline ("may have been" stays). Optional: `summary`, a sentence for
  the list and the description where the first sentence of `what` will not do (`layouts/_partials/news-summary.html`),
  and `corrected`, the date of a correction, whose note goes at the foot of the body.
- **The body,** below the front matter, in Markdown, makes an item longer than its lead, with these sections, each a
  `##` heading, in this order: background; what happened (the details and the dates); who is affected (platforms,
  versions, apps, places); what a person can do (only what the sources support); what is disputed or not known; and
  the sources, all of them, the primary first and the front matter's two first. About 400 to 700 words in English.
  It is translated and reviewed with the lead (ADR 0030), and says nothing stronger than its sources. The item's page
  shows the lead, then the body; an item without a body shows the lead and its two sources.
- **Categories:** each item has one to three of the seven in `hugo.toml`'s `news_categories`, the same keys in each of
  its languages (`categories: ["malware", "flaws"]`): `spyware`, `malware`, `flaws`, `data`, `vpns`, `law`,
  `own-findings` (the project's own findings, ADR 0064). A new category is a decision, not an edit.
- **The list** (`layouts/section.html`, `layouts/_partials/news-list.html`) shows every item, newest first, with its
  date, title, summary and categories, each linking to its page; each keeps its anchor, `/news/#<item>`, so that old
  links land one link from the page. At its top the filter: "All", then each category's page, plain links, the current
  one marked `aria-current="page"`. Each category's page (`layouts/term.html`) lists only its items.
- **The item's page** (`layouts/news/page.html`) carries microdata, a `NewsArticle` with only what the page shows:
  headline, the date published, the date of a correction, the language, the categories, and the project as publisher;
  never an author.
- **The item's side column** (`_partials/news-side.html`, the maintainer's choice of 2026-12-21 after a reading of six
  news sites): the text at 35em, about seventy characters a line, and on a screen of 68rem or more a column at the
  page's far side with the body's sections (where the item has a body), up to five more items of its first category,
  and every category; below 68rem it follows the text. Links only, outside the `NewsArticle`.
- **The search** is the site's one script, `assets/news-search.js`, the project's own, with no library: on the news's
  list and category pages only, deferred, with a Subresource Integrity hash. It is a narrow exception to the rule of no
  script, decided by the maintainer (ADR 0063, amendment 1, point 4): the box stays `hidden` unless the script runs, so
  that without it nothing breaks and nothing dead shows, and the filter works without it. It fetches its language's
  index, `news/index.json` (`layouts/section.searchindex.json`), from the site itself only when the reader first
  focuses the box or types, and matches in the browser, ignoring case and accents, with ي and ی, and ك and ک, as one
  letter, diacritics and the zero-width non-joiner ignored, and Chinese as a substring. The query is never sent,
  never put in an address, never stored. `scripts/check-site.py` allows exactly this file, by its SHA-384
  (`SEARCH_SHA384`), on exactly these pages, and counts it in their first load: a change to the script is a change of
  that hash too. The server allows it on the news's paths only (`server/news-search-csp.sh` in the strategy
  repository); every other path's Content-Security-Policy still allows no script.

## Accessibility

The site aims at WCAG 2.2, level AA, in every language, as [docs/ACCESSIBILITY.md](../docs/ACCESSIBILITY.md) says. Two
checks hold it there:

- `scripts/check-site.py`, in CI, for what needs no browser:
  - each page's `lang` and `dir`;
  - one `h1` and no skipped heading level (a house rule);
  - a name for every link, control, picture and drawing, holding its visible text where it has one;
  - the language list's `lang` and `hreflang`;
  - one `<main id="main">` with a link to it first in the body;
  - zoom never blocked;
  - a role and a name for every box that takes the focus;
  - the stylesheet's colours: every text colour on every ground, and the pairs listed in the script, at least 4.5:1
    in both schemes; a focus ring that stands out at least 3:1 where a component has its own colour; a rule for
    readers who ask for less motion. A colour used for text or ground that the script does not list fails, so add a
    new colour to its lists.
- `scripts/a11y-site.sh`, locally before a deployment: axe-core in Chrome over every page in both schemes at 1280 and
  320 px, reflow, text spacing, text at 200%, a keyboard walk that measures each focus ring, and pictures with forced
  colours. Its packages are pinned in `scripts/a11y-site/package-lock.json`. It writes to `build/a11y-site/`. Read
  its "to review" lines too: they are what axe could not decide.

Tables in a page's text scroll inside a box of their own on narrow screens (`layouts/_markup/render-table.html`). A
picture that carries meaning has `alt`; a drawing has `role="img"` and an `aria-label`, or `aria-hidden="true"` if it
only decorates.

## Search engines

The goal (maintainer, 2026-11-23): a search for Datapavan in any of the eight languages finds this site and the
repository first, not a copy of the app from somewhere else; the AI assistants that answer from search indexes can
find and cite it; and the guides are found by the questions they answer. Nothing on the site tracks visitors for
this: the engines' own consoles report searches and clicks.

- **`robots.txt`** (`layouts/robots.txt`): every crawler is welcome, AI crawlers included, since the project is open
  source and wants models to describe it correctly. Only `/download/`, the signed APKs, is left out.
- **`sitemap.xml`** (`layouts/sitemapindex.xml`): one file at the root with every page of every language, each with its
  translations and English as `x-default`. Hugo's per-language sitemaps are removed by `scripts/build-site.sh`,
  since English's would sit under `/en/`, where a sitemap may not list the root's pages. Each page's `lastmod` is the
  date its `<main>` last changed, from `data/lastmod.json`, which `scripts/lastmod.py` keeps: a build moves a date
  only when that page's hash does, and `--check` fails if the ledger is behind. A guide whose steps wait is left out
  (`noindex, follow`, from `scripts/guides.py`), and stays on the guides' index.
- **Each page's head** (`layouts/baseof.html`): its own title (the main page's says what Datapavan is, `home_title`,
  while its heading keeps the slogan; a news category's says that it is news, "Malware · News · Datapavan";
  `/your-number/` names there what people search for, a SIM swap, `number.head` in `data/text`), a
  description of its own (`desc_*`, `news_lead` and `a11y_aim` in `data/text`; a guide's opening), one canonical
  address, matching `og:url`, its translations, and a link
  preview: one large card for every language (`static/images/card.png`), and `og:locale` with an alternate for each
  translation (each language's `locale` in `hugo.toml`). The main page's hero says what Datapavan is in one sentence
  too (`home_define`).
- **`llms.txt`** (`layouts/home.llms.txt`, [llmstxt.org](https://llmstxt.org)): what Datapavan is and every page, in
  plain text for AI assistants, written from the same data as the pages. No large engine has said it reads the file;
  it costs nothing to keep. Only the root one is kept, and it links the other languages.
- **schema.org data** (`layouts/home.html`): the site's name, with the names in other scripts, and the app as a
  SoftwareApplication, as microdata rather than JSON-LD, so that structured data needs no script tag: what the page
  shows of it (icon, screenshots, the checks as its features, Android 10 or newer, free, its eight languages). Never a
  rating or a review, which there is none of; no FAQPage. The project as an Organization on the root (the
  maintainer, 2026-11-26), and as the publisher of each news item's `NewsArticle` (`layouts/news/page.html`).
- **`404.html`** (`layouts/404.html`): the page a missing address gets, with the 404 status, from the server's
  `handle_errors` (`server/site.sh` in the strategy repository). It is kept out of the indexes and links every
  language's main page; only the root one is kept, and since it is served at any depth, its links start at the root.
- **IndexNow:** the key file `static/<key>.txt`. After a deploy, `scripts/indexnow.py --since <commit> --send`, with
  the commit the server had before, tells Bing, Yandex, Naver and Seznam which pages changed, removed ones included;
  without `--since` it sends every page, for a first run. Google reads the sitemap.
- **The consoles:** Google Search Console holds datapavan.org as a domain property, and Yandex Webmaster holds it too,
  each verified by its own TXT record in the domain's DNS, which must stay; Bing Webmaster Tools imported it from
  Google's (all on 2026-11-23). Each gets the sitemap once it is live. Bing's AI Performance report shows where
  Copilot's answers cite the site.

`scripts/check-site.py` checks all of it: robots.txt, the sitemap against the pages, llms.txt's links, the key file,
and on every page
one canonical address and a title no other page of its language has. For the news it checks too that every item has its
page in every language it has a file for, kept in the indexes, its English one in `llms.txt`, its anchor on the list,
and its microdata; that its categories are one to three of the seven, the same in each language; and that each
category has its page in each language, the filter marking it.
