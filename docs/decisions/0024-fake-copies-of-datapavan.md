# 0024. Fake copies of Datapavan

- Status: Accepted
- Date: 2026-10-31
- Decided by: mehdashti
- Amended on 2026-12-03: point 8 quotes ADR 0045 decision 4's sentence as amended that day.
- Amended on 2026-12-15, with [ADR 0060](0060-sensor-log-and-the-usb-grant.md)'s acceptance: point 8's sentence gains
  its clause on the grant over USB, which the app, the README and the website take with 0.3.0 (called 0.2.2 until 2026-12-23).

## Context
Datapavan checks whether other apps are genuine (ADR 0018) and whether the phone's system key can be
trusted (ADR 0023). The more people use it, the more fake copies of Datapavan itself will spread
through channels, app mirrors and messaging groups: the very problem it detects for others. A fake
copy could collect what Datapavan sees, or tell people that their modified apps are genuine.

An app cannot prove its own authenticity from inside. A modified copy can remove any self-check and
show any fingerprint it likes. The check that decides must therefore happen outside the copy being
judged. Projects with the same problem (Signal, Briar, GrapheneOS) publish their signing fingerprints
and point to external verifiers; none of them has partner tools that check each other's copies.

## Decision
The defence is layered, from the first public release:

1. **Android after the first install.** Android refuses an update signed with another key, so a phone
   that has a genuine copy cannot be "updated" to a fake. The first install is the moment of risk, and
   the documentation says so.
2. **Published fingerprints, everywhere.** The SHA-256 of the app's signing certificate is published
   on the website and its mirrors, in the README, in every release note signed with signify, on the
   project's accounts and in partners' documentation, with an entry for AppVerifier (an open-source app
   that compares an installed app's key with a published value).
3. **Trusted channels.** F-Droid (which checks reproducible builds), Google Play, GitHub Releases and
   the website. Release announcements are signed, so that channel operators can check them too.
4. **Mutual checks.** Datapavan lists its own official keys in `data/app-signers`, and partner tools
   (for example VPN and circumvention apps) are invited to list Datapavan's. A genuine Datapavan, or a
   partner's tool, can then judge a copy of Datapavan on the same phone. Datapavan also notes apps
   that use its name or icon (the lookalike notice, ADR 0018 decision 8).
5. **A self-check as a speed bump only.** The app compares its own signing key with the one built
   into it and shows the result, which stops naive repackaging but not a determined forger. The screen
   says plainly that the real check is the published fingerprint, compared from outside.
6. **Reproducible builds,** so that anyone can rebuild a release from source and compare.
7. **Takedowns.** With the registered trademark, the project asks stores and channels to remove fakes,
   and watches for them.
8. **One sentence to teach,** with a part for each edition ([ADR 0045](0045-three-editions-of-one-app.md),
   decision 4, as amended on 2026-12-03): "Genuine Datapavan Basic never has internet access. Genuine Datapavan
   Advanced uses it only for your apps' traffic and to look up names. It sends nothing to the project. It never asks
   for your camera, microphone, location, contacts, messages or call log. Datapavan asks for a grant over USB only
   through its own guide, for one permission. No Datapavan app ever asks you for money." The clause on the grant comes
   with 0.3.0, which brings the grant (ADR 0060). So a copy of Basic that asks for
   internet access, or a copy of Advanced that asks for one of those permissions, is not genuine (ADR 0045,
   decision 4, and the build's check of each edition, ADR 0045, decision 9). Basic's page
   "Is this copy genuine?" takes this sentence with the release of Advanced's 0.2.0; until then it teaches
   "Genuine Datapavan Basic has no internet access and never asks for it", which stays true of Basic. When a later
   version needs other access, the sentence changes with it, and the release notes say so.

## Consequences
- The signing key's custody matters more than ever: it is made offline, with a documented ceremony
  and a second custodian, before the first release (the data-signing key follows DATA-PACKS.md).
- The first release cannot ship until the fingerprints are published in at least two independent
  places and the self-check and lookalike notice are built.
- Partners get a short guide for listing Datapavan's keys and for pointing their users to it.
- Datapavan's own entry in `data/app-signers` is added with the first release, from the published
  fingerprint (grade 1).
- Limits accepted: a user who installs a fake first and never compares a fingerprint is not protected
  by anything inside the fake; the defence is that the genuine paths are easy and well known.
