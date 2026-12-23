# "Your number and your SIM": the record

What stands behind two things of [ADR 0050](decisions/0050-operators-and-sim-cards.md): the page "Your number and your SIM"
(decision 3), in both editions and on the website, and the SIM's operator with the self-check of carrier privileges
(decision 1). The page's words are the app's `number_*` strings, its order is `NUMBER_SECTIONS`
(`android/app/src/main/java/org/visadahyu/datapavan/ui/NumberScreen.kt`), and `scripts/number-page.py` writes the website's
page from both. The same script, in `scripts/check.sh data`, holds every claim of the page to a row below.

## The page's claims

Each row is one string of the page and the sources that carry it, by their keys in the next table.

| String | Sources |
| --- | --- |
| `number_intro` | etsi-102221, fbi-2022 |
| `number_codes_body` | cisa-2024, eff-others, fbi-2022, eff-2fa |
| `number_instead_body` | cisa-2024, eff-2fa |
| `number_instead_passkey` | eff-2fa, cisa-2024 |
| `number_instead_app` | google-authenticator, eff-2fa |
| `number_instead_sms` | eff-2fa, nist-63b |
| `number_instead_after` | cisa-2024, google-2sv, eff-2fa |
| `number_messengers_body` | telegram-faq, whatsapp-manage, whatsapp-recover, whatsapp-reset, signal-pin |
| `number_telegram` | telegram-faq |
| `number_whatsapp` | whatsapp-manage, whatsapp-reset |
| `number_signal` | signal-pin |
| `number_messengers_other` | none: advice, no claim about a service |
| `number_accounts_recovery` | soups-2020, fbi-2022, eff-2fa |
| `number_accounts_never` | whatsapp-recover, fbi-2022 |
| `number_accounts_operator` | cisa-2024, fcc-2023 |
| `number_pin_body` | etsi-102221 |
| `number_pin_where` | aosp-settings |
| `number_pin_care` | etsi-102221, aosp-settings, aosp-keyguard |
| `number_pin_after` | google-sim, aosp-settings, etsi-102221 |
| `number_can_cell` | eff-location |
| `number_can_sms` | eff-others, cisa-2024 |
| `number_can_copy` | fbi-2022, eff-others, telegram-faq |
| `number_can_update` | etsi-102225, etsi-102226 |
| `number_can_commands` | etsi-102223, aosp-stk |
| `number_cannot_read` | eff-others, eff-encryption |
| `number_cannot_call` | aosp-stk |
| `number_signs_signal` | fbi-2022 |
| `number_signs_airplane` | aosp-airplane |
| `number_signs_limits` | adr-0050 |

## The sources

"Read" is the day the page was read for these texts; 2026-11-14 is ADR 0050's reading, whose section "Sources" says how.

| Key | Source | Address | Read |
| --- | --- | --- | --- |
| adr-0050 | Datapavan, ADR 0050: what an app without system privileges can see | https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0050-operators-and-sim-cards.md | 2026-12-23 |
| aosp-airplane | Android's source, Android 17: ServiceStateTracker | https://android.googlesource.com/platform/frameworks/opt/telephony/+/android-17.0.0_r2/src/java/com/android/internal/telephony/ServiceStateTracker.java | 2026-12-23 |
| aosp-keyguard | Android's source, Android 17: the lock screen's words on the PIN and the PUK | https://android.googlesource.com/platform/frameworks/base/+/android-17.0.0_r2/packages/SystemUI/res-keyguard/values/strings.xml | 2026-12-23 |
| aosp-settings | Android's source, Android 10 and 17: the settings' words on the lock of the SIM | https://android.googlesource.com/platform/packages/apps/Settings/+/android-17.0.0_r2/res/values/strings.xml | 2026-12-23 |
| aosp-stk | Android's source, Android 17: the SIM Toolkit | https://android.googlesource.com/platform/packages/apps/Stk/+/android-17.0.0_r2/src/com/android/stk/StkAppService.java | 2026-12-23 |
| cisa-2024 | CISA, Mobile Communications Best Practice Guidance, December 2024 | https://www.cisa.gov/sites/default/files/2024-12/guidance-mobile-communications-best-practices.pdf | 2026-12-23 |
| eff-2fa | EFF, How to: Enable Two-factor Authentication | https://ssd.eff.org/module/how-enable-two-factor-authentication | 2026-12-23 |
| eff-encryption | EFF, What Should I Know About Encryption? | https://ssd.eff.org/module/what-should-i-know-about-encryption | 2026-12-23 |
| eff-location | EFF, Mobile Phones: Location Tracking | https://ssd.eff.org/module/mobile-phones-location-tracking | 2026-12-23 |
| eff-others | EFF, Communicating with Others | https://ssd.eff.org/module/communicating-others | 2026-12-23 |
| etsi-102221 | ETSI TS 102 221 V18.4.0, clauses 11.1.9 and 11.1.13 | https://www.etsi.org/deliver/etsi_ts/102200_102299/102221/18.04.00_60/ts_102221v180400p.pdf | 2026-12-23 |
| etsi-102223 | ETSI TS 102 223 V18.3.0, clause 6.4 | https://www.etsi.org/deliver/etsi_ts/102200_102299/102223/18.03.00_60/ts_102223v180300p.pdf | 2026-11-14 |
| etsi-102225 | ETSI TS 102 225 V19.0.0 | https://www.etsi.org/deliver/etsi_ts/102200_102299/102225/19.00.00_60/ts_102225v190000p.pdf | 2026-11-14 |
| etsi-102226 | ETSI TS 102 226 V19.0.0 | https://www.etsi.org/deliver/etsi_ts/102200_102299/102226/19.00.00_60/ts_102226v190000p.pdf | 2026-11-14 |
| fbi-2022 | FBI, PSA I-020822-PSA, 2022 | https://www.ic3.gov/PSA/2022/PSA220208 | 2026-12-23 |
| fcc-2023 | FCC, Report and Order FCC 23-95, 2023 | https://www.govinfo.gov/content/pkg/FR-2023-12-08/html/2023-26338.htm | 2026-12-23 |
| google-2sv | Google, Turn on 2-Step Verification | https://support.google.com/accounts/answer/185839 | 2026-12-23 |
| google-authenticator | Google, Get verification codes with Google Authenticator | https://support.google.com/accounts/answer/1066447 | 2026-12-23 |
| google-sim | Google, Protect your SIM with a PIN | https://support.google.com/android/answer/15146908 | 2026-12-23 |
| nist-63b | NIST SP 800-63B-4, section 3.1.3.3 | https://pages.nist.gov/800-63-4/sp800-63b.html | 2026-12-23 |
| signal-pin | Signal, Signal PIN | https://support.signal.org/hc/en-us/articles/360007059792-Signal-PIN | 2026-12-23 |
| soups-2020 | Lee, Kaiser, Mayer and Narayanan, SOUPS 2020 (the abstract) | https://www.usenix.org/conference/soups2020/presentation/lee | 2026-11-14 |
| telegram-faq | Telegram, FAQ: How does 2-Step Verification work? | https://telegram.org/faq#q-how-does-2-step-verification-work | 2026-12-23 |
| whatsapp-manage | WhatsApp, How to manage two-step verification settings | https://faq.whatsapp.com/1920866721452534 | 2026-12-23 |
| whatsapp-recover | WhatsApp, How to recover a compromised account | https://faq.whatsapp.com/1131652977717250 | 2026-12-23 |
| whatsapp-reset | WhatsApp, Can't remember password | https://faq.whatsapp.com/2183055648554771 | 2026-12-23 |

No name or address of a source, and no line of the page, names a country, so that the page can stand on the phone or in the
browser of someone whose phone may be searched. ADR 0050 cites one more paper on copies of a SIM given by order, whose address
does; the page does not make that claim.

**What the readings leave open:**

- **WhatsApp's pages** answered a plain download with an error, and were read through a tool that gives a page's points and
  not its text. The way to the setting, the change from a PIN to a password and the reset after seven days are as it gave
  them. A person reads the three pages in a browser before the release.
- **Signal's page** says that the registration lock ends after seven days "of inactivity", and that turning it on starts that
  count once the number is registered elsewhere. The page says "in which you do not use Signal", and to get a number that
  someone else registered back within seven days. It refused the unit's reviewer, so a person reads it with WhatsApp's three.
- **The FCC's help pages** refused a download and were left; the order itself was read, at its part on account locks.
- **The SIM's lock in Settings** is named in our own words, not by Android's label: the label would need rows in
  `data/android-labels` ([ADR 0054](decisions/0054-android-labels-read-from-the-phone.md)), which a phone has to show first.
- **Airplane mode and Wi-Fi calling.** Airplane mode turns the mobile radio off, but Android's source keeps the phone
  registered with the operator over Wi-Fi (IWLAN) while it is on (`ServiceStateTracker.processIwlanRegistrationInfo`), so
  calls and SMS can go through and the operator sees that the phone is there. The page says so. EFF's page on location says
  that nothing hides a phone from its operator while it is on, has a SIM and transmits. Read, not run on a phone.
- **A PIN that the phone keeps itself.** Android 17's source has a mode in which the phone sets the SIM's PIN and enters it
  (`sim_pin_protection_mode_automatic` in Settings' strings). Whether a phone shows it is not known, so the page does not
  speak of it.
- The help pages of the services change. `HELP_PAGES_READ` in `NumberScreen.kt` is the date the page shows; whoever reads
  the pages again moves it and the dates above together, and the check fails until they agree.

## What Android says of the SIM

Read in Android's source on 2026-12-23 at `android-10.0.0_r47`, `android-11.0.0_r48`, `android-12.0.0_r34`,
`android-13.0.0_r83`, `android-14.0.0_r75`, `android-15.0.0_r36`, `android-16.0.0_r4` and `android-17.0.0_r2`:
`TelephonyManager` at each; `SubscriptionManager`, `PhoneInterfaceManager`, `UiccController` and `UiccProfile` at Android
10 and 17, and the first two at 14 as well. **Read, not run:** no phone and no emulator has shown these lines yet (`scripts/verify-sim.sh`
is the check for emulators), and makers ship telephony of their own.

None of these calls carries `@RequiresPermission` at any of the releases, and the two that ask the telephony service check none:

| Call | What it gives | Notes |
| --- | --- | --- |
| `SubscriptionManager.getDefaultSubscriptionId` | the default SIM: the one for calls, or for data on a device that makes none | when that one is not active, another active one |
| `getSimState` | absent, waiting for a PIN or a PUK, ready, and others | with no default SIM: absent when every slot is empty, else unknown |
| `getSimOperatorName` | the name on the SIM | the operator's configuration can set another; with no name on the SIM, Android's list gives one |
| `getSimCarrierIdName` | the name in Android's list of operators | null where the list does not know the SIM |
| `getSimOperator` | the country's and the network's codes, five or six digits | the start of the IMSI, which every SIM of the network shares |
| `getSimCountryIso` | the country, from the country's code | the operator's configuration can set another |
| `hasCarrierPrivileges` | whether the SIM gives the calling app carrier privileges | of the default SIM alone; "no" as well while the SIM's rules are not read or failed to load, which an app cannot tell apart, so the card says that Android names none |

From Android 15 the calls that ask the telephony service can throw `UnsupportedOperationException` on a device that declares no
subscriptions; Datapavan asks nothing where the device declares no telephony, and a call that throws counts as no answer.

| Case | What the card says |
| --- | --- |
| No SIM, on a phone whose every slot Android calls absent | "Android shows no SIM, and no eSIM in use." |
| No SIM, on a phone with an eSIM chip and no eSIM in use | "Android shows no SIM that it can read now. The phone may have none in use, ..." Android's last state of such a slot is "not ready", not "absent", so with no default SIM it answers "unknown" (`SubscriptionInfoUpdater.handleSimNotReady` at Android 10, `UiccController` at 17), as for a SIM that is off or in error. |
| Two SIMs | The default one, and a line that says so. On such a phone the plain calls answer for different SIMs: `getSimOperator` takes the one for data first, `getSimOperatorName` the default. The card asks for one SIM by its subscription, so the name and the codes are the same SIM's. |
| An eSIM in use | The same as a card. Whether it is an eSIM cannot be told without `READ_PHONE_STATE`, and is not claimed. |
| Airplane mode | The operator, where the phone still reads the SIM with its radio off. Where the radio goes away altogether, Android drops the card: the state is then not "ready", and the line says that airplane mode is on and that no SIM can be read. Which phones do which is not measured. |
| Waiting for its PIN or PUK | "The SIM is locked.", and whom to ask for the PUK |
| Off in the settings, blocked for good, locked to a network, in error, or not ready yet | "Android shows no SIM that it can read now. The phone may have none in use, or the SIM may be off or not ready yet." |

The SIM is read when its card comes on the screen and again at each return to it, since the card says "now"; the audit does
not read it. An operator's name or code left over from before counts for nothing unless the SIM is ready. Nothing of this is
kept: it lives in memory while the card is shown. The build reads every method that an APK's code calls, allows the nine of `SimCollector` in
Android's telephony, the seven above among them, and refuses any other (`simCardCalls` in `android/app/build.gradle.kts`): so
no phone number, IMSI, ICCID or IMEI, whose permissions no edition holds either, and not the network or the country the phone is
in now, which Android tells to any app.
