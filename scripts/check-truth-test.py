#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks that scripts/check-truth.py catches what each of its checks is for.

    scripts/check-truth-test.py

Each check is run on the repository's own files, which must pass, and then on a copy with one false
statement planted, which must fail. A check that never fails would let a false statement through unseen.
Part of scripts/check.sh.
"""
import datetime
import importlib.util
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
sys.dont_write_bytecode = True  # no __pycache__ in scripts/
spec =importlib.util.spec_from_file_location("check_truth", HERE / "check-truth.py")
truth = importlib.util.module_from_spec(spec)
spec.loader.exec_module(truth)
read = truth.read

failures = []


def expect(name, problems, caught):
    """caught: whether the check must report a problem."""
    if bool(problems) != caught:
        failures.append(f"{name}: expected {'a problem' if caught else 'none'}, got {problems or 'none'}")


def swap(text, old, new):
    assert old in text, f"the fixture lost {old!r}"
    return text.replace(old, new, 1)


def on_gone(hugo_text):
    """The website's download button and its APK moved from the offered release to the newest tag never published.
    The APK's name carries its edition from 0.2.1 on (datapavan-basic-0.2.1.apk), so only its version is swapped."""
    apk = truth.re.search(r'^release_apk = ".*"$', hugo_text, truth.re.M).group(0)
    return swap(swap(hugo_text, f'release_tag = "v{offered}"', f'release_tag = "v{gone}"'),
                apk, apk.replace(offered, gone))


# Releases.
tags = truth.release_tags()
changelog = read("CHANGELOG.md")
# A tag never published is marked [YANKED] in its changelog heading and is not a release (docs/RELEASE.md).
yanked = sorted(set(truth.re.findall(r"^## \[([\d.]+)\] - [0-9-]+ \[YANKED\]$", changelog, truth.re.M)), key=truth.version)
latest = max((tag for tag in tags if tag not in yanked), key=truth.version)
status = {p: read(p) for p in truth.RELEASE_STATUS}
gradle = read("android/app/build.gradle.kts")
hugo = read("site/hugo.toml")
# From a candidate's tag, pushed before signing, to its publication commit, the status lines and the download button
# still name the release the website offers, an older tag (docs/RELEASE.md, step 5): the tests of the status lines and
# the button plant into that release. Otherwise it is the latest tag.
offered = truth.re.search(r'release_tag = "v([\d.]+)"', hugo).group(1)
shown = offered if offered in tags and offered not in yanked and truth.version(offered) < truth.version(latest) else latest
published = tags[shown].isoformat()
expect("releases as they are", truth.check_releases(tags, changelog, status, gradle, hugo), False)
expect("a [YANKED] mark on a version that no tag has",
       truth.check_releases(tags, swap(changelog, "## [Unreleased]", "## [Unreleased]\n\n## [9.9.9] - 2000-01-01 [YANKED]"), status, gradle, hugo), True)
if yanked:
    gone = yanked[-1]
    gone_heading = next(line for line in changelog.splitlines() if line.startswith(f"## [{gone}] - "))
    # Unmarked, it reads as a release: a false one the check can see while it is newer than every release, when the
    # status lines and the button would have to name it. Once a later release is out (0.2.1 after 0.2.0), it would be
    # an older release that nothing names, and the plant is not a false statement the check reads.
    if truth.version(gone) > truth.version(latest):
        expect("a tag never published whose section lost its [YANKED] mark, so that it reads as the latest release",
               truth.check_releases(tags, swap(changelog, gone_heading, gone_heading.removesuffix(" [YANKED]")), status, gradle, hugo), True)


# The tests below plant into the files as they stood at the latest release. Between a release candidate's commit
# and its tag, the app is built at the candidate's version and date, and the changelog has the candidate's dated
# section, which the check takes as the release in preparation.
built_name = truth.re.search(r'versionName = "([\d.]+)"', gradle).group(1)
built_date = truth.re.search(r'"RELEASE_DATE", "\\"([0-9-]+)\\""', gradle).group(1)
latest_heading = next(line for line in changelog.splitlines() if line.startswith(f"## [{latest}] - "))
if built_name != latest:
    candidate_heading = f"## [{built_name}] - {built_date}"
    expect("a release candidate: the app at a newer version, its dated section, no tag yet",
           truth.check_releases(tags, changelog, status, gradle, hugo), False)
    expect("a dated section for a version the app is not built as",
           truth.check_releases(tags, swap(changelog, candidate_heading, f"## [9.9.9] - {built_date}"), status, gradle, hugo), True)
    expect("a release candidate whose section has another date than the app's",
           truth.check_releases(tags, swap(changelog, candidate_heading, f"## [{built_name}] - 2000-01-01"), status, gradle, hugo), True)
    # From the candidate's tag, pushed before signing, to the publication commit: the status lines and the download
    # button still name the release the website offers.
    tagged = {**tags, built_name: datetime.date.fromisoformat(built_date)}
    expect("the candidate tagged, not yet published: the status lines and the button on the offered release",
           truth.check_releases(tagged, changelog, status, gradle, hugo), False)
    expect("in that window, a status line that names an older release than the one offered",
           truth.check_releases(tagged, changelog, {**status, "README.md": status["README.md"].replace(latest, "0.0.9")}, gradle, hugo), True)
    expect("in that window, a download button on an older release than a tag's",
           truth.check_releases(tagged, changelog, status, gradle, swap(hugo, f'release_tag = "v{latest}"', 'release_tag = "v0.0.1"')), True)
    if yanked:
        expect("in that window, a download button on a tag never published",
               truth.check_releases(tagged, changelog, status, gradle, on_gone(hugo)), True)
    expect("a newer tag than the app's version, with the status lines on an older release",
           truth.check_releases({**tagged, "9.9.9": tags[latest]}, swap(changelog, "## [Unreleased]", f"## [Unreleased]\n\n## [9.9.9] - {tags[latest].isoformat()}"),
                                status, gradle, hugo), True)
    changelog = changelog.replace(candidate_heading + "\n", "", 1)
    gradle = swap(swap(gradle, f'versionName = "{built_name}"', f'versionName = "{latest}"'),
                  f'\\"{built_date}\\"', f'\\"{latest_heading.rsplit(" ", 1)[1]}\\"')
    expect("the files as they stood at the latest release", truth.check_releases(tags, changelog, status, gradle, hugo), False)
else:
    if yanked:
        expect("a download button on a tag never published", truth.check_releases(tags, changelog, status, gradle, on_gone(hugo)), True)
    expect("a dated section that no tag published",
           truth.check_releases(tags, swap(changelog, "## [Unreleased]", "## [Unreleased]\n\n## [9.9.9] - 2000-01-01"), status, gradle, hugo), True)
expect("no tags", truth.check_releases({}, changelog, status, gradle, hugo), True)
if yanked:
    expect("the app built at a tag never published, with that section's date",
           truth.check_releases(tags, changelog, status,
                                swap(swap(gradle, f'versionName = "{latest}"', f'versionName = "{gone}"'),
                                     f'\\"{latest_heading.rsplit(" ", 1)[1]}\\"', f'\\"{gone_heading.split(" ")[3]}\\"'), hugo), True)
wrong_day = (tags[shown] - datetime.timedelta(days=3)).isoformat()
expect("a status line with the wrong date",
       truth.check_releases(tags, changelog, {**status, "SECURITY.md": swap(status["SECURITY.md"], published, wrong_day)}, gradle, hugo), True)
expect("a status line that names an older release",
       truth.check_releases(tags, changelog, {**status, "README.md": status["README.md"].replace(shown, "0.0.9")}, gradle, hugo), True)
expect("a release missing from the changelog",
       truth.check_releases(tags, swap(changelog, f"## [{latest}]", "## [9.9.9]"), status, gradle, hugo), True)
heading = next(line for line in changelog.splitlines() if line.startswith(f"## [{latest}] - "))
built = heading.rsplit(" ", 1)[1]
far = (tags[latest] - datetime.timedelta(days=6)).isoformat()
expect("a changelog date far from the tag (the app built with the same date)",
       truth.check_releases(tags, swap(changelog, heading, f"## [{latest}] - {far}"), status,
                            swap(gradle, f'\\"{built}\\"', f'\\"{far}\\"'), hugo), True)
expect("an app built with another date than the changelog's",
       truth.check_releases(tags, changelog, status, swap(gradle, f'\\"{built}\\"', f'\\"{published}\\"') if built != published
                            else swap(gradle, f'\\"{built}\\"', '\\"2000-01-01\\"'), hugo), True)
expect("an app older than the release", truth.check_releases(tags, changelog, status, swap(gradle, f'versionName = "{latest}"', 'versionName = "0.0.1"'), hugo), True)
expect("a download button on an older release", truth.check_releases(tags, changelog, status, gradle, swap(hugo, f'release_tag = "v{shown}"', 'release_tag = "v0.0.1"')), True)

# The website's comparison.
compare = {language: read(f"site/content/compare/index.{language}.md") for language in truth.SITE_LANGUAGES}
row = next(line for line in reversed(compare["en"].splitlines()) if line.startswith("|"))
expect("the comparison as it is", truth.check_comparison(compare, hugo), False)
expect("a new release beside the old comparison",
       truth.check_comparison(compare, swap(hugo, f'release_tag = "v{offered}"', 'release_tag = "v9.9.9"')), True)
expect("one language's comparison left behind",
       truth.check_comparison({**compare, "ru": compare["ru"].replace(f"| {offered} | {offered} |", "| 0.0.1 | 0.0.1 |")}, hugo), True)
expect("a version in another script's digits, left behind",
       truth.check_comparison({**compare, "fa": compare["en"].replace(row, row.replace(offered, "۰.۰.۱"))}, hugo), True)
expect("one edition left behind",
       truth.check_comparison({**compare, "en": swap(compare["en"], row, row.replace(offered, "0.0.1", 1))}, hugo), True)
expect("a comparison without its table", truth.check_comparison({**compare, "de": "no table"}, hugo), True)

# Decisions.
decisions = truth.adr_files(truth.ROOT / "docs/decisions")
index = read("docs/decisions/README.md")
design = read("docs/DESIGN.md")
expect("decisions as they are", truth.check_decisions(decisions, index, design), False)
row = next(line for line in index.splitlines() if line.startswith("| [0043]"))
expect("an ADR missing from the index", truth.check_decisions(decisions, swap(index, row + "\n", ""), design), True)
expect("a status the ADR does not have",
       truth.check_decisions(decisions, swap(index, row, row.replace("| Accepted |", "| Proposed |")), design), True)
expect("DESIGN.md's table drifting from the index",
       truth.check_decisions(decisions, index, swap(design, "| Apache-2.0 licence |", "| Apache licence |")), True)
expect("an index row for an ADR with no file",
       truth.check_decisions(decisions, index + "| [0999](0999-none.md) | Nothing | Accepted |\n", design), True)

# Dated status lines.
roadmap = read("ROADMAP.md")
newest = max(date for _, _, date in decisions.values())
expect("status dates as they are", truth.check_status_dates(roadmap, design, newest, published), False)
expect("a roadmap status older than the newest decision",
       truth.check_status_dates(roadmap, design, "2099-01-01", published), True)

# Build facts.
readme = read("README.md")
adr_0003 = read("docs/decisions/" + decisions["0003"][0])
contributing = read("CONTRIBUTING.md")
gradles = {p: read(p) for p in ("android/app/build.gradle.kts", "android/network/build.gradle.kts")}
languages = {app: truth.language_folders(f"android/{app}") for app in ("app", "network")}
expect("build facts as they are", truth.check_build(readme, adr_0003, contributing, gradles, languages), False)
expect("the README naming another Android version",
       truth.check_build(swap(readme, "Android 10 or", "Android 11 or"), adr_0003, contributing, gradles, languages), True)
expect("a language the apps have and CONTRIBUTING.md does not name",
       truth.check_build(readme, adr_0003, contributing, gradles, {**languages, "app": languages["app"] | {"tr"}}), True)
expect("a language CONTRIBUTING.md names that the apps lack",
       truth.check_build(readme, adr_0003, contributing, gradles, {**languages, "network": languages["network"] - {"fa"}}), True)

# Datasets.
sources = {d: (read(f"{d}/SOURCE"), {n: len(truth.rows(read(f"{d}/{f}"))) for n, f in c.items()})
           for d, c in truth.DATASET_COUNTS.items()}
changelog_now = read("CHANGELOG.md")
expect("datasets as they are", truth.check_datasets(sources, readme, changelog_now), False)
signers_source, signers_counts = sources["data/app-signers"]
expect("a SOURCE count one off",
       truth.check_datasets({**sources, "data/app-signers": (signers_source, {**signers_counts, "apps": signers_counts["apps"] + 1})}, readme, changelog_now), True)
expect("the README's count of known apps one off",
       truth.check_datasets(sources, readme.replace(f"certificates of {signers_counts['apps']} apps", f"certificates of {signers_counts['apps'] - 1} apps"), changelog_now), True)
site_words = read("site/data/text/en.json")
expect("the website's count of known apps as it is", truth.check_datasets(sources, readme, changelog_now, site_words), False)
expect("the website's count of known apps one off",
       truth.check_datasets(sources, readme, changelog_now, site_words.replace(f"For {signers_counts['apps']} known apps", f"For {signers_counts['apps'] - 6} known apps")), True)
tools_count = sources["data/tools"][1]["apps"]
expect("the changelog's size of the table of tools one off",
       truth.check_datasets(sources, readme, swap(changelog_now, f"It holds {tools_count} apps", f"It holds {tools_count - 7} apps")), True)

# Milestones.
expect("milestones as they are", truth.check_milestones(readme, roadmap), False)
in_progress = next(line for line in roadmap.splitlines() if line.startswith("| M") and line.rstrip().endswith("🔄 |"))
expect("a milestone done in the roadmap but in progress in the README",
       truth.check_milestones(readme, swap(roadmap, in_progress, in_progress[: in_progress.rindex("🔄")] + "✅ |")), True)

for failure in failures:
    print(failure)
print(f"check-truth-test: {len(failures)} failures")
sys.exit(1 if failures else 0)
