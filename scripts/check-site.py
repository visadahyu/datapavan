#!/usr/bin/env python3
"""Checks the built website in docs/site (site/README.md): no script but the news's search, exactly that file by its
hash on exactly the news's lists (ADR 0063, amendment 1, point 4), nothing from another server, about
200 KB or less on a first load before images, and every link inside the site leads somewhere. For search engines
(site/README.md, "Search engines"): robots.txt, one sitemap at the root that lists every page and nothing else,
llms.txt's links, the IndexNow key file, and on every page one canonical address, matching its og:url, with a title and a description no other page of
its language has. For accessibility (site/README.md, "Accessibility"), what needs no browser: each page's language and direction,
one h1 and no skipped heading level, names for links, controls, pictures and drawings, the language list's languages, one
main with a link to it first, zoom allowed, and the contrast of the stylesheet's colours in both schemes. The rest is
scripts/a11y-site.sh's, run locally. For the news (ADR 0063, amendment 1): a page for every item in every language it
has a file for, each kept in the indexes and its English one in llms.txt, its anchor kept on the list; every item's
categories valid, one to three, the same in each language; its title for search results no wider than HEAD_WIDTH; and each
category's page in each language, with the filter marking it."""
import base64
import datetime
import gzip
import hashlib
import html as markup
import json
import re
import sys
import unicodedata
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SITE = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "docs/site"
LIMIT = 200 * 1024
FP = "FA:6A:24:04:2A:BC:AC:8B"
BASE = "https://datapavan.org/"
LANGS = ("fr", "de", "es", "ru", "zh", "ar", "fa")
# The page a missing address gets: the server answers 404 with it at any address (server/site.sh in the strategy
# repository), so it has no address of its own, and every link on it starts at the site's root.
NOT_FOUND = "404.html"
# The site's one script, the news's search (ADR 0063, amendment 1, point 4; site/assets/news-search.js): allowed by its
# SHA-384 alone, so that a change to it is a change here too, and only on the news's list and category pages, which
# load it deferred, with this hash for Subresource Integrity. Any other script, anywhere, fails.
SEARCH_SHA384 = "1H4C1BWeUKRRTJfuy4amsyDtluDT+VAhoJKubW8Zt3qHrceDjpODCyZrnKSGGUU2"
SEARCH_FILE = re.compile(r"news/search\.[0-9a-f]{96}\.js")
SEARCH_PAGES = re.compile(rf"(?:(?:{'|'.join(LANGS)})/)?news/(?:category/[a-z-]+/)?index\.html")
SEARCH_TAG = re.compile(r'<script src="([^"]+)" integrity="sha384-([^"]+)" defer></script>')


def main():
    bad = []
    pages = sorted(SITE.rglob("*.html"))
    print(f"{'page':24} {'gzipped':>8} {'fonts':>7} {'load':>7}")
    for page in pages:
        name = str(page.relative_to(SITE))
        html = page.read_text(encoding="utf-8")
        script = 0
        if "<script" in html:
            problem, script = search_script(page, name, html)
            if problem:
                bad.append(problem)
        elif SEARCH_PAGES.fullmatch(name):
            bad.append(f"{name}: a news list without its search script")
        for pattern, what in (
            (r"<iframe|<object|<embed", "frame"),
            (r'<link\b(?![^>]*rel="?(alternate|icon|apple-touch-icon|canonical)")', "a link tag other than alternate, an icon or canonical"),
            (r'(src|srcset)="?https?:|url\(\s*["\']?https?:|@import|rel="?icon"? href="?https?:', "loads from another server"),
            (r'\son[a-z]+="', "inline event handler"),
        ):
            if re.search(pattern, html):
                bad.append(f"{name}: {what}")
        fonts = 0
        for url in set(re.findall(r"url\(([^)\"']+)\)", html)):
            target = internal(page, url)
            if target is None or not target.exists():
                bad.append(f"{name}: missing {url}")
            else:
                fonts += target.stat().st_size
        load = len(gzip.compress(html.encode(), 9, mtime=0)) + fonts + script
        print(f"{name:24} {len(gzip.compress(html.encode(), 9, mtime=0)):8} {fonts:7} {load:7}")
        if load > LIMIT:
            bad.append(f"{name}: first load is {load} bytes")
        for link in re.findall(r'(?:href|src)="?([^"\s>]+)', html):
            target = internal(page, link)
            if target is None:
                continue
            # A release's signed files are published beside the site, not built with it (site/README.md).
            if target.is_relative_to(SITE.resolve() / "download"):
                continue
            if not target.exists():
                bad.append(f"{name}: broken link {link}")
            # A page is linked by its clean address, its folder, as its canonical names it: a link to its index.html
            # is a second address of it, which search engines then hold as a duplicate (Search Console, 2026-11-26).
            elif link.split("#")[0].split("?")[0].endswith("index.html"):
                bad.append(f"{name}: link {link} names index.html; link the page's folder")
            elif target.is_dir() and not (target / "index.html").exists():
                bad.append(f"{name}: link {link} is a folder with no page")
    bad += search(pages)
    bad += news()
    for extra in sorted(f for f in SITE.rglob("*") if f.suffix in (".js", ".mjs")
                        and not SEARCH_FILE.fullmatch(str(f.relative_to(SITE)))):
        bad.append(f"{extra.relative_to(SITE)}: a script file other than the news's search")
    # The mark as search results and phones show it (scripts/site-images.sh), and the browser bar's colour in each
    # scheme: the page's paper.
    paper = schemes((ROOT / "site/assets/style.css").read_text(encoding="utf-8"))
    for page in pages:
        html = page.read_text(encoding="utf-8")
        for rel, href in (("icon", "favicon.ico"), ("icon", "favicon.svg"), ("icon", "favicon-192.png"),
                          ("apple-touch-icon", "apple-touch-icon.png")):
            if not re.search(rf'<link rel="{rel}" href="[./]*{re.escape(href)}"', html):
                bad.append(f"{page.relative_to(SITE)}: no {rel} {href}")
        for scheme in ("light", "dark"):
            colour = paper[scheme].get("--paper", "")
            if f'<meta name="theme-color" content="{colour}" media="(prefers-color-scheme: {scheme})">' not in html:
                bad.append(f"{page.relative_to(SITE)}: no theme-color {colour}, the paper of the {scheme} scheme")
    # An element of nothing but microdata still takes a place in the layout: as a child of a grid or a flex row, an
    # empty cell that pushes the rest out of place. Microdata goes inside an element that shows something.
    for page in pages:
        html = page.read_text(encoding="utf-8")
        for grid in re.findall(r'<div class="(hero)"[^>]*>(?:<meta [^>]*>|\s)*<div[^>]*>(?:<meta [^>]*>|\s)*</div>', html):
            bad.append(f"{page.relative_to(SITE)}: a div of nothing but meta elements is a cell of .{grid}'s grid")
    bad += accessibility(pages)
    home = pages and (SITE / "index.html").read_text(encoding="utf-8")
    if not home or FP not in home:
        bad.append("index.html: no signing fingerprint")
    card = SITE / "images/card.png"
    if not card.exists() or card.read_bytes()[16:24] != (1200).to_bytes(4, "big") + (630).to_bytes(4, "big") \
            or card.stat().st_size >= 300_000:
        bad.append("images/card.png, the link preview, is missing, not 1200 x 630, or not under 300 KB")
    security = SITE / ".well-known/security.txt"
    if not security.exists():
        bad.append(".well-known/security.txt is missing")
    else:
        # RFC 9116: Expires is required, and a stale file tells reporters the contacts may be dead. Renew it a
        # month ahead, at most a year out (site/static/.well-known/security.txt).
        expires = [line.split(":", 1)[1].strip() for line in security.read_text(encoding="utf-8").splitlines()
                   if line.startswith("Expires:")]
        if len(expires) != 1:
            bad.append(".well-known/security.txt: needs exactly one Expires line")
        else:
            when = datetime.datetime.fromisoformat(expires[0].replace("Z", "+00:00"))
            if when - datetime.datetime.now(datetime.timezone.utc) < datetime.timedelta(days=30):
                bad.append(f".well-known/security.txt: Expires {expires[0]} is less than 30 days away; renew it")
    for problem in bad:
        print(problem)
    print(f"site: {len(pages)} pages, {len(bad)} problems")
    return 1 if bad else 0


def search_script(page, name, html):
    """The news's search script on PAGE: exactly one tag, deferred, with its integrity hash, naming the one allowed
    file, only on the news's list and category pages. A problem, or none, and the file's size for the first load."""
    tags = re.findall(r"<script\b", html)
    found = SEARCH_TAG.findall(html)
    if not SEARCH_PAGES.fullmatch(name):
        return f"{name}: a script, which only the news's lists may load (their search)", 0
    if len(tags) != 1 or len(found) != 1:
        return f"{name}: the news's search must be its one script tag, exactly <script src integrity defer></script>", 0
    src, integrity = found[0]
    target = internal(page, src)
    if target is None or not target.is_file() or not SEARCH_FILE.fullmatch(str(target.relative_to(SITE.resolve()))):
        return f"{name}: its script {src} is not the news's search file", 0
    digest = base64.b64encode(hashlib.sha384(target.read_bytes()).digest()).decode()
    if digest != SEARCH_SHA384:
        return f"{name}: the news's search file's SHA-384 is {digest}, not check-site.py's SEARCH_SHA384", 0
    if markup.unescape(integrity) != digest:
        return f"{name}: the search script's integrity is not its file's SHA-384", 0
    return None, target.stat().st_size


# What search results show of a title, about: in letters, a Chinese character counting as two (site/README.md, "News").
HEAD_WIDTH = 60


def width(text):
    """How wide a line of text is, in letters: a wide character is two, a joiner or a vowel sign above a letter none."""
    return sum(0 if unicodedata.category(c) in ("Mn", "Cf") else 2 if unicodedata.east_asian_width(c) in "WF" else 1 for c in text)


def news():
    """The news (ADR 0063, amendment 1): each item's page in each language it has a file for, its categories, its
    anchor on the list, and each category's page with the filter."""
    bad = []
    content = ROOT / "site/content/news"
    keys = json.loads(re.search(r"^news_categories = (\[.*\])$", (ROOT / "site/hugo.toml").read_text(encoding="utf-8"),
                                re.M)[1])
    llms = (SITE / "llms.txt").read_text(encoding="utf-8") if (SITE / "llms.txt").exists() else ""
    items = {}
    for source in sorted(content.glob("*.md")):
        if source.name.startswith("_"):
            continue
        slug, lang = source.name.rsplit(".", 2)[:2]
        prefix = "" if lang == "en" else lang + "/"
        found = re.search(r"^categories: (\[.*\])$", source.read_text(encoding="utf-8"), re.M)
        cats = json.loads(found[1]) if found else []
        if not 1 <= len(cats) <= 3 or len(set(cats)) != len(cats) or set(cats) - set(keys):
            bad.append(f"site/content/news/{source.name}: categories {cats}: one to three of {keys}")
        if items.setdefault(slug, cats) != cats:
            bad.append(f"site/content/news/{source.name}: categories {cats}, not its other languages' {items[slug]}")
        page = SITE / f"{prefix}news/{slug}/index.html"
        if not page.exists():
            bad.append(f"{prefix}news/{slug}/index.html is missing: the item has a file in {lang}")
            continue
        html = page.read_text(encoding="utf-8")
        for prop in ('itemtype="https://schema.org/NewsArticle"', 'itemprop="headline"', 'itemprop="datePublished"',
                     f'itemprop="inLanguage" content="{lang}"', 'itemprop="publisher"'):
            if prop not in html:
                bad.append(f"{prefix}news/{slug}/index.html: its microdata has no {prop}")
        if '<meta name="robots"' in html:
            bad.append(f"{prefix}news/{slug}/index.html is kept out of the indexes")
        title = re.search(r"<title>([^<]*)</title>", html)
        head = markup.unescape(title[1]).split(" · ")[0] if title else ""
        if width(head) > HEAD_WIDTH:
            bad.append(f"{prefix}news/{slug}/index.html: its title for search results is {width(head)} letters wide, over {HEAD_WIDTH}: "
                       "give the item a shorter `head`")
        listing = SITE / f"{prefix}news/index.html"
        listed = listing.read_text(encoding="utf-8") if listing.exists() else ""
        if not re.search(rf'<li id="{re.escape(slug)}">(?:(?!</li>).)*?href="[./]*{prefix}news/{re.escape(slug)}/"', listed, re.S):
            bad.append(f"{prefix}news/index.html: no <li id=\"{slug}\"> linking its page, which old links need")
        if lang == "en" and f"]({BASE}news/{slug}/)" not in llms:
            bad.append(f"llms.txt leaves out news/{slug}/")
    for lang in ("en",) + LANGS:
        prefix = "" if lang == "en" else lang + "/"
        built = {p.name for p in (SITE / f"{prefix}news/category").glob("*") if p.is_dir()}
        for extra in sorted(built - set(keys)):
            bad.append(f"{prefix}news/category/{extra}/ is no category of hugo.toml's news_categories")
        for key in [""] + keys:
            path = f"{prefix}news/" + (f"category/{key}/" if key else "")
            page = SITE / path / "index.html"
            if not page.exists():
                bad.append(f"{path}index.html is missing")
                continue
            html = page.read_text(encoding="utf-8")
            nav = re.findall(r'<nav class="cats"[^>]*>(.*?)</nav>', html, re.S)
            links = re.findall(r'<a href="([^"]+)"([^>]*)>', nav[0]) if len(nav) == 1 else []
            if len(links) != len(keys) + 1:
                bad.append(f"{path}index.html: its filter needs All and the {len(keys)} categories")
                continue
            current = [href for href, attributes in links if 'aria-current="page"' in attributes]
            if len(current) != 1 or not current[0].endswith(f"{prefix}news/" + (f"category/{key}/" if key else "")):
                bad.append(f"{path}index.html: its filter must mark this page, and only it, aria-current=\"page\"")
            if lang == "en" and key and f"]({BASE}{path})" not in llms:
                bad.append(f"llms.txt leaves out {path}")
    return bad


def internal(page, link):
    """The file that a link on PAGE leads to inside the site, or None for a link out of it or within the page. A link
    to the site by its full address (https://datapavan.org/...) or from its root (/...) is inside it too, and is held
    to the same rules as a relative one: a search engine follows it the same way (Search Console, 2026-11-26)."""
    path = link.split("#")[0].split("?")[0]
    if link.startswith(BASE):
        return (SITE / path[len(BASE):]).resolve()
    if path.startswith("/") and not path.startswith("//"):
        return (SITE / path.lstrip("/")).resolve()
    if re.match(r"[a-z]+:|//|#", link):
        return None
    return (page.parent / path).resolve()


def not_found(html):
    """The page for a missing address: kept out of the indexes, with no address of its own, linking every language's
    main page from the root, since it is served at any depth."""
    bad = []
    if '<meta name="robots" content="noindex">' not in html:
        bad.append(f"{NOT_FOUND}: needs <meta name=\"robots\" content=\"noindex\">")
    if re.search(r'<link rel="(canonical|alternate)"|property="og:url"', html):
        bad.append(f"{NOT_FOUND}: has an address of its own (a canonical, alternate or og:url)")
    links = re.findall(r'(?:href|src)="?([^"\s>]+)', html) + re.findall(r"url\(([^)\"']+)\)", html)
    for link in links:
        if not re.match(r"/(?!/)|[a-z]+:|#", link):
            bad.append(f"{NOT_FOUND}: link {link} does not start at the site's root, so it breaks below the root")
    main = html[html.find("<main"):html.find("</main>")]
    for lang in ("en",) + LANGS:
        home = "/" if lang == "en" else f"/{lang}/"
        if not re.search(rf'<a href="{home}" hreflang="{lang}" lang="{lang}"', main):
            bad.append(f"{NOT_FOUND}: does not link the main page in {lang}, {home}")
    return bad


def search(pages):
    """What search engines read: robots.txt, the sitemap, the IndexNow key, and each page's address and title."""
    bad = []
    robots = SITE / "robots.txt"
    if not robots.exists() or f"Sitemap: {BASE}sitemap.xml" not in robots.read_text(encoding="utf-8"):
        bad.append("robots.txt is missing or does not name the sitemap")
    keys = [f for f in SITE.glob("*.txt") if re.fullmatch(r"[0-9a-f]{32}", f.stem)]
    if len(keys) != 1 or keys[0].read_text(encoding="utf-8").strip() != keys[0].stem:
        bad.append("needs exactly one IndexNow key file, <key>.txt holding the key (site/static)")
    addresses, titles, descriptions = {}, {}, {}
    # Pages kept out of the indexes (a guide whose steps wait, scripts/guides.py): out of the sitemap and llms.txt
    # too, and still on the guides' index, where readers find them.
    hidden = set()
    for page in pages:
        name = str(page.relative_to(SITE))
        html = page.read_text(encoding="utf-8")
        if name == NOT_FOUND:
            bad += not_found(html)
            continue
        canonical = re.findall(r'<link rel="canonical" href="([^"]+)"', html)
        og = re.findall(r'<meta property="og:url" content="([^"]+)"', html)
        if len(canonical) != 1 or og != canonical:
            bad.append(f"{name}: needs one canonical link, matching og:url")
            continue
        address = canonical[0]
        if not address.startswith(BASE) or "index.html" in address:
            bad.append(f"{name}: canonical {address} is not a clean address on {BASE}")
        if address != BASE + name.removesuffix("index.html"):
            bad.append(f"{name}: canonical {address} is not this page's address")
        addresses[address] = name
        # A link preview: the card, large, and the page's locale with one alternate per translation.
        if '<meta property="og:image" content="https://datapavan.org/images/card.png">' not in html or \
                '<meta name="twitter:card" content="summary_large_image">' not in html:
            bad.append(f"{name}: needs the card as og:image and twitter:card summary_large_image")
        locales = re.findall(r'<meta property="og:locale" content="([a-z]{2}_[A-Z]{2})">', html)
        alternates = re.findall(r'<meta property="og:locale:alternate" content="([a-z]{2}_[A-Z]{2})">', html)
        translations = re.findall(r'<link rel="alternate" hreflang="(?!x-default)[^"]+"', html)
        if len(locales) != 1 or len(set(alternates)) != len(alternates) or len(alternates) != len(translations) - 1 \
                or locales[0] in alternates:
            bad.append(f"{name}: needs one og:locale and an og:locale:alternate for each translation")
        robots = re.findall(r'<meta name="robots" content="([^"]*)"', html)
        if robots:
            if robots != ["noindex, follow"]:
                bad.append(f"{name}: robots {robots}: a page is either indexed or noindex, follow")
            hidden.add(address)
        language = name.split("/")[0] if name.split("/")[0] in LANGS else "en"
        title = re.search(r"<title>([^<]*)</title>", html)
        if not title:
            bad.append(f"{name}: no title")
        elif (language, title[1]) in titles:
            bad.append(f"{name}: same title as {titles[language, title[1]]}")
        else:
            titles[language, title[1]] = name
        # Each page says what it is in a description of its own: one shared by several pages tells a search engine
        # nothing about any of them (the site for search engines, fix 3).
        description = re.findall(r'<meta name="description" content="([^"]*)"', html)
        if len(description) != 1 or not description[0].strip():
            bad.append(f"{name}: needs one description")
        elif (language, description[0]) in descriptions:
            bad.append(f"{name}: same description as {descriptions[language, description[0]]}")
        else:
            descriptions[language, description[0]] = name
    llms = SITE / "llms.txt"
    if not llms.exists() or not llms.read_text(encoding="utf-8").startswith("# Datapavan\n"):
        bad.append("llms.txt is missing or does not start with its title")
    else:
        for address in re.findall(r"\]\((https://datapavan\.org/[^)]*)\)", llms.read_text(encoding="utf-8")):
            if address not in addresses:
                bad.append(f"llms.txt links {address}, which is no page here")
            elif address in hidden:
                bad.append(f"llms.txt links {address}, which is kept out of the indexes")
    guides = SITE / "guides/index.html"
    linked = set(re.findall(r'href="([^"#]+)"', guides.read_text(encoding="utf-8"))) if guides.exists() else set()
    for address in sorted(hidden):
        if address.startswith(BASE + "guides/") and address.removeprefix(BASE + "guides/") not in linked:
            bad.append(f"{addresses[address]} is kept out of the indexes, and the guides' index does not link it")
    sitemap = SITE / "sitemap.xml"
    if not sitemap.exists():
        return bad + ["sitemap.xml is missing"]
    ns = {"s": "http://www.sitemaps.org/schemas/sitemap/0.9"}
    listed = [loc.text for loc in ET.parse(sitemap).getroot().iterfind("s:url/s:loc", ns)]
    # Every address with the date its content last changed (scripts/lastmod.py).
    for url in ET.parse(sitemap).getroot().iterfind("s:url", ns):
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", url.findtext("s:lastmod", "", ns)):
            bad.append(f"sitemap.xml gives {url.findtext('s:loc', '', ns)} no lastmod")
    for address in sorted(set(listed) - set(addresses)):
        bad.append(f"sitemap.xml lists {address}, which is no page here")
    for address in sorted(set(addresses) - set(listed) - hidden):
        bad.append(f"sitemap.xml leaves out {addresses[address]}")
    for address in sorted(set(listed) & hidden):
        bad.append(f"sitemap.xml lists {addresses[address]}, which is kept out of the indexes")
    if len(listed) != len(set(listed)):
        bad.append("sitemap.xml lists an address twice")
    return bad


RTL = ("ar", "fa")
# The stylesheet's colours (site/assets/style.css): every text colour on every ground, as the app's ThemeTest does, and
# the pairs that only ever meet each other. A colour the stylesheet uses for text or ground that is in none of these
# fails, so that a new colour cannot skip the check.
TEXT = ("--ink", "--mute", "--lab", "--tag")
GROUNDS = ("--paper", "--panel", "--band")
PAIRS = (("--paper", "--lab"), ("--paper", "--ink"), ("--on-deep", "--deep"), ("--own-t", "--own-p"), ("--own-ink", "--own-p"))
# Grounds that carry no text of their own colour: the plan's bars are drawn, not read.
DRAWN = ("--lab",)


def luminance(colour):
    def channel(c):
        c /= 255
        return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = (int(colour[i:i + 2], 16) for i in (1, 3, 5))
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)


def contrast(a, b):
    high, low = sorted((luminance(a), luminance(b)), reverse=True)
    return (high + 0.05) / (low + 0.05)


def blend(colour, ground, alpha):
    mix = (round(alpha * int(colour[i:i + 2], 16) + (1 - alpha) * int(ground[i:i + 2], 16)) for i in (1, 3, 5))
    return "#" + "".join(f"{c:02X}" for c in mix)


def schemes(css):
    """The colour tokens in the light scheme, and in the dark one (the light ones with the dark scheme's changes)."""
    light = {}
    for body in re.findall(r"(?<![\w)])(?:^|[}\s]):root\{([^}]*)\}", css):
        light.update(re.findall(r"(--[\w-]+):(#[0-9A-Fa-f]{6})", body))
    dark, chosen = dict(light), {}
    found = 0
    for body in re.findall(r'@media\s*\(\s*prefers-color-scheme\s*:\s*dark\s*\)\s*\{\s*:root:not\(\[data-theme="light"\]\)\s*\{([^}]*)\}', css):
        dark.update(re.findall(r"(--[\w-]+)\s*:\s*(#[0-9A-Fa-f]{6})", body))
        found += 1
    # The dark scheme a reader chooses on the page must be the one the phone's setting gives.
    for body in re.findall(r':root\[data-theme="dark"\]\s*\{([^}]*)\}', css):
        chosen.update(re.findall(r"(--[\w-]+)\s*:\s*(#[0-9A-Fa-f]{6})", body))
    return {"light": light, "dark": dark, "found": found, "chosen": chosen}


def stylesheet(focusable):
    """The stylesheet's colours: text at least 4.5:1 on its grounds in both schemes, a focus ring at least 3:1 on the
    grounds around it, a motion rule where anything moves. FOCUSABLE is the classes the pages give to links and
    controls."""
    bad = []
    css = (ROOT / "site/assets/style.css").read_text(encoding="utf-8")
    for colour in sorted(set(re.findall(r"(?<![-\w])color:var\((--[\w-]+)\)", css))):
        if colour not in TEXT and colour not in (p[0] for p in PAIRS):
            bad.append(f"style.css: text colour {colour} is in no pair of check-site.py's TEXT, GROUNDS and PAIRS")
    for ground in sorted(set(re.findall(r"background(?:-color)?:var\((--[\w-]+)\)", css))):
        if ground not in GROUNDS and ground not in (p[1] for p in PAIRS) and ground not in DRAWN:
            bad.append(f"style.css: ground {ground} is in no pair of check-site.py's TEXT, GROUNDS and PAIRS")
    parsed = schemes(css)
    if not parsed["found"]:
        bad.append("style.css: no dark scheme found (@media (prefers-color-scheme:dark) with :root:not([data-theme=\"light\"]))")
    for token, value in parsed["chosen"].items():
        if parsed["dark"].get(token) != value:
            bad.append(f"style.css: {token} is {value} in :root[data-theme=\"dark\"] but {parsed['dark'].get(token)} in the dark scheme")
    for scheme, tokens in ((k, parsed[k]) for k in ("light", "dark")):
        pairs = [(t, g) for t in TEXT for g in GROUNDS] + list(PAIRS)
        for text, ground in pairs:
            if text not in tokens or ground not in tokens:
                bad.append(f"style.css: {text} or {ground} has no {scheme} value")
            elif contrast(tokens[text], tokens[ground]) < 4.5:
                bad.append(f"style.css: {text} on {ground} is {contrast(tokens[text], tokens[ground]):.2f}:1 in the {scheme} scheme")
        # The name's Latin letters beside a name in another script are drawn lighter (.lat2) on the page's paper.
        alpha = re.search(r"\.lat2\{[^}]*opacity:([.\d]+)", css)
        if alpha:
            seen = blend(tokens["--lab"], tokens["--paper"], float(alpha[1]))
            if contrast(seen, tokens["--paper"]) < 4.5:
                bad.append(f"style.css: .lat2 is {contrast(seen, tokens['--paper']):.2f}:1 in the {scheme} scheme")
        # A focus ring drawn in the element's own colour: where a component has a colour of its own, its ring must
        # be given one that stands out from the grounds around it (WCAG 2.4.7; 3:1, the house rule after 1.4.11).
        for name, own in re.findall(r"(?:^|[}\s])\.([\w-]+)\{[^}]*(?<![-\w])color:var\((--[\w-]+)\)", css):
            ring = re.search(r"\." + re.escape(name) + r":focus-visible\{[^}]*outline-color:var\((--[\w-]+)\)", css)
            colour = ring[1] if ring else own
            for ground in GROUNDS:
                if name not in focusable or colour not in tokens:
                    continue
                if contrast(tokens[colour], tokens[ground]) < 3:
                    bad.append(f"style.css: the focus ring of .{name} ({colour}) is {contrast(tokens[colour], tokens[ground]):.2f}:1 on {ground} in the {scheme} scheme")
    if not re.search(r"a:focus-visible,summary:focus-visible[^{]*\{outline:3px solid currentColor", css):
        bad.append("style.css: links and the language list need a visible focus ring")
    if re.search(r"animation|transition", css) and "@media (prefers-reduced-motion:reduce)" not in css:
        bad.append("style.css: something moves, and nothing stops it for readers who ask for less motion")
    return bad


def accessibility(pages):
    """What needs no browser, on every page; scripts/a11y-site.sh checks the rest locally."""
    focusable = set()
    for page in pages:
        for classes in re.findall(r'<(?:a|summary)\b[^>]*\bclass="([^"]+)"', page.read_text(encoding="utf-8")):
            focusable.update(classes.split())
    bad = stylesheet(focusable)
    for page in pages:
        name = str(page.relative_to(SITE))
        html = page.read_text(encoding="utf-8")
        language = name.split("/")[0] if name.split("/")[0] in LANGS else "en"
        direction = "rtl" if language in RTL else "ltr"
        if not re.search(rf'<html lang="{language}" dir="{direction}">', html):
            bad.append(f"{name}: <html> needs lang=\"{language}\" and dir=\"{direction}\"")
        levels = [int(n) for n in re.findall(r"<h([1-6])\b", html)]
        if levels.count(1) != 1:
            bad.append(f"{name}: needs exactly one h1, has {levels.count(1)}")
        # House rule: no heading level skipped (WCAG asks only that the levels be true).
        for before, after in zip(levels, levels[1:]):
            if after > before + 1:
                bad.append(f"{name}: h{after} follows h{before}")
                break
        for img in re.findall(r"<img\b[^>]*>", html):
            if not re.search(r'\balt="', img):
                bad.append(f"{name}: a picture without alt: {img[:60]}")
        for svg in re.findall(r"<svg\b[^>]*>", html):
            if 'aria-hidden="true"' not in svg and not ('role="img"' in svg and re.search(r'aria-label="[^"]+"', svg)):
                bad.append(f"{name}: a drawing that is neither hidden nor named: {svg[:60]}")
        for tag, attributes, inner in re.findall(r"<(a|summary)\b([^>]*)>(.*?)</\1>", html, re.S):
            label = re.search(r'aria-label="([^"]*)"', attributes)
            text = " ".join(re.sub(r"<[^>]+>", " ", inner).split())
            pictures = re.findall(r'<img\b[^>]*alt="([^"]+)"', inner)
            if not (label and label[1].strip()) and not text and not pictures:
                bad.append(f"{name}: a {tag} without a name: <{tag}{attributes[:50]}>")
            elif label and text and text.casefold() not in label[1].casefold():
                bad.append(f"{name}: the {tag} \"{text[:30]}\" is named \"{label[1][:30]}\", which leaves out its visible text")
        lists = re.findall(r'<details class="lng">(.*?)</details>', html, re.S)
        if len(lists) != 1:
            bad.append(f"{name}: needs one language list")
        else:
            for link in re.findall(r"<a\b[^>]*>", lists[0]):
                if not re.search(r'\blang="[\w-]+"', link) or not re.search(r'\bhreflang="[\w-]+"', link):
                    bad.append(f"{name}: a language in the language list without lang and hreflang: {link[:60]}")
        if html.count("<main") != 1 or '<main id="main">' not in html:
            bad.append(f"{name}: needs one <main id=\"main\">")
        first = re.search(r"<body>\s*(<a\b[^>]*>)", html)
        if not first or 'href="#main"' not in first[1]:
            bad.append(f"{name}: the first thing in the body must be the link to the content, #main")
        viewport = re.search(r'<meta name="viewport" content="([^"]*)"', html)
        scale = viewport and re.search(r"maximum-scale=([\d.]+)", viewport[1])
        if not viewport or re.search(r"user-scalable=(no|0)", viewport[1]) or (scale and float(scale[1]) < 5):
            bad.append(f"{name}: the viewport must let readers zoom (house rule: no maximum-scale below 5)")
        # Every link to a file of the repository names one that exists (the privacy and accessibility pages are written
        # from the repository's documents, their links resolved at build time).
        for path in re.findall(r'href="https://github\.com/visadahyu/datapavan/blob/main/([^"#?]*)', html):
            if not path:
                bad.append(f"{name}: links the repository's branch and no file of it: a link within the page was taken for one to a file")
            elif not (ROOT / path).exists():
                bad.append(f"{name}: links the repository's {path}, which does not exist")
        for element in re.findall(r"<(?!a\b|summary\b)\w+\b[^>]*\btabindex=\"0\"[^>]*>", html):
            if 'role="region"' not in element or not re.search(r'aria-label="[^"]+"', element):
                bad.append(f"{name}: a box that takes the focus needs role=\"region\" and a name: {element[:60]}")
    return bad + site_map(pages)


def site_map(pages):
    """Each language's map lists every page of its language, and, outside English, the English pages that have no
    translation in it (the guides), each of those marked as English (WCAG 2.4.5 and 3.1.2)."""
    bad = []
    names = {str(p.relative_to(SITE)) for p in pages} - {NOT_FOUND}
    def language(name):
        return name.split("/")[0] if name.split("/")[0] in LANGS else "en"
    for lang in ("en",) + LANGS:
        prefix = "" if lang == "en" else lang + "/"
        map_page = SITE / prefix / "map/index.html"
        if not map_page.exists():
            bad.append(f"{prefix}map/index.html is missing")
            continue
        html = map_page.read_text(encoding="utf-8")
        body = html[html.index("<main"):html.index("</main>")]
        listed, unmarked = set(), []
        for attributes in re.findall(r"<li><a ([^>]*)>", body):
            href = re.search(r'href="([^"]+)"', attributes)[1]
            # A page is listed by its folder: the page is that folder's index.html.
            resolved = (map_page.parent / href).resolve()
            if resolved.is_dir():
                resolved = resolved / "index.html"
            target = str(resolved.relative_to(SITE.resolve()))
            listed.add(target)
            if language(target) != lang and not (re.search(r'(?<![\w-])lang="en"', attributes) and re.search(r'(?<![\w-])dir="ltr"', attributes)):
                unmarked.append(target)
        own = {n for n in names if language(n) == lang}
        if lang != "en":
            # English pages with no page of the same path in this language: the guides.
            own |= {n for n in names if language(n) == "en" and (prefix + n) not in names}
        for missing in sorted(own - listed):
            bad.append(f"{prefix}map/index.html leaves out {missing}")
        for extra in sorted(listed - own):
            bad.append(f"{prefix}map/index.html lists {extra}, which is not a page of its language")
        for target in unmarked:
            bad.append(f"{prefix}map/index.html lists {target} without lang=\"en\" and dir=\"ltr\"")
    return bad


if __name__ == "__main__":
    sys.exit(main())
