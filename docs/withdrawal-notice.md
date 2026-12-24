<!--
The notice published when a release is withdrawn (docs/RELEASE.md, "Withdrawing a release"), written in advance so
that it does not have to be written in a hurry. Copy it, fill in every part in angle brackets, keep the lines that
apply to the edition withdrawn and delete the others, and keep it plain: what is wrong, what it can do on a phone, and
what to do. Name no person, no country and no other app's maker. This comment is not published: on the website the
copy becomes site/content/withdrawn/index.en.md, without it, with the title in its front matter.
-->

# Datapavan <Basic, Advanced, or Basic and Advanced> <version> is withdrawn

On <date>, we withdrew Datapavan <edition or editions> <version>, released on <release date>.

**Why:** <one or two plain sentences: what is wrong, and what it can do on a phone. If it is a security flaw that is
not fixed yet, say only what a user needs to know to protect themselves, and that the details follow with the fix.>

**What to do:**

- **If you have not installed <version>:** <with an earlier release: "install <previous version> from the website or
  from GitHub, or wait for <fixed version>"; for an edition with no earlier release, as Datapavan Advanced 0.2.1 was, or
  whose earlier release has a known weakness, as 0.2.1 has for Datapavan Advanced 0.2.2: "do not install it; wait for
  <fixed version>">.
- **If you installed <version>:** <what to do now, for example: "turn Datapavan Advanced's VPN off on its network
  screen until you have <fixed version>".> Android does not let an older version be installed over a newer one, so
  the fix comes as a new version, <fixed version>, which we will publish <when, or "as soon as it is ready">.
  - <With an earlier release that has no known weakness:> To go back to <previous version> now, uninstall <version> first. That deletes
    everything Datapavan kept on this phone.
  - <Otherwise:> To stop using it now, uninstall it. That deletes everything it kept on
    this phone: <for Datapavan Advanced: its settings, your WireGuard configurations, the apps you left out or chose to
    log, and the connection log>. Your other apps go back to connecting directly, or through your own VPN.
- **Your copy is still genuine:** its signing key did not leak, and "Is this copy genuine?" still says so.
  <If a key did leak, delete this line and follow docs/RELEASE.md, "Rotating a key", step 6, whose public notice says
  what to do.>
- <If only one edition is withdrawn:> Datapavan <the other edition> <version> is not affected, and stays offered.

The APK of <version> is no longer offered on GitHub, on the website <and, from 2027, on F-Droid, once its reviewers
have taken it out>. Its signed release notes and SHA256SUMS stay on GitHub, so that a copy already installed can
still be checked.

Questions: the issue tracker, <https://github.com/visadahyu/datapavan/issues>. Anything private:
security@datapavan.org.
