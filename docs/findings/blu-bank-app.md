# Blu (bank app) 3.11.0.40: the clipboard, development hosts and marketing services

- **Published:** 2026-12-19, under [ADR 0064](../decisions/0064-findings-in-other-makers-apps.md), decision 1: an
  app's own behaviour is published directly, whoever the maker is. The maker was not asked before publication.
- **App:** Blu, the app of Blu Bank, a digital bank of Bank Saman; package `com.samanpr.blu`, version 3.11.0.40. Its
  signing certificate names "Saman PR"; its SHA-256 begins `209c5bbe` and ends `a46ef2`. It was not checked against a
  fingerprint the bank publishes. The APK's own file hash was not recorded.
- **Where it came from:** installed from a file on 2026-11-12. Google Play's web store answered "not found" for its
  package on 2026-12-19, in the three countries' stores checked. Its listing on Cafe Bazaar, an Android store, showed version 3.12.0.43 on 2026-12-19, updated on 14 December 2026; that version was not tested.
- **Method:** a lab test on the project's own phone, running Android 11, on 2026-11-12, with two looks: one when the
  app was opened, and one of about two minutes while it was in use. Its network connections were read from the
  phone's own socket tables and, on the first look, from the project's network part; addresses were matched to host
  names by looking up, on the phone itself, the names found in the app. Its use of the clipboard was read from
  Android's record of each app's access to protected operations (app-ops). Its APK was read on a computer, never run
  there.
- **The phone's VPN during the two looks:** on the first look, the project's network part held the phone's VPN, so
  Blu went out without an Iranian address. On the second, a VPN app with an Iranian address held it (Pars VPN, the
  subject of [another page](pars-vpn-open-proxy.md)), and Blu's connections went through that VPN's server. Apart
  from that VPN on the first look, nothing on the phone was changed for the test.

## What was seen

1. **It read the clipboard when it was opened.** On the second look, Android's app-ops record dated Blu's last read
   of the clipboard to the moment it was opened, and it did not read it again in the two minutes of use; on the first
   look, the record showed a read about eight and a half minutes before the check. Android 11 shows no notice when an app reads the clipboard; Android 12 and later show
   a short message when an app reads text copied in another app. What Blu does with what it reads was not seen.
2. **It connected to two marketing services beside the bank's own server.** In the window of use, its connections
   went to `app.blubank.com`, the bank's own server, and to:
   - WebEngage, a marketing-analytics service (`c.ir0.webengage.com` and `wsdk-files.ir0.webengage.com`). A new
     connection to it opened in the same second as Blu lost focus, by Blu's own log;
   - AdTrace, an install-attribution service (`app.adtrace.io`).

   On the first look, in the two minutes or so after it was opened, its only connections were to the two WebEngage
   hosts; none went to the bank's server. Why none did in that window was not established. The contents of these
   connections are encrypted and were not read.

## What was read in its code, and not seen running

3. **Its release build carries development and test hosts.** Beside the bank's servers, the code names two hosts on
   the bank's own domain whose names mark them as a development server and a user-acceptance test server. They are
   not named here.
4. **It carries a crash-reporting setting for a development server.** The code holds a setting for Sentry, a
   crash-reporting service (a DSN), whose host is named as a development server, on a domain other than that of the
   bank's app servers; who runs that domain was not checked. The setting is not published. No connection to it was seen in the windows of the test, so whether the release build sends crash reports there was
   not established.
5. **What its code can read and check.** The code, Blu's own or that of the libraries it carries, can read the
   phone's Android ID, serial number and IMEI, the advertising ID, the SIM's operator, the location, the contacts,
   the clipboard and the name of the Wi-Fi access point, and it checks whether the phone is rooted, whether a VPN is
   on, whether it runs in an emulator, whether Frida or Xposed (tools for changing how apps run) are present, and
   whether accessibility services are on. This is what the code can do, not proof that it does it.
6. **Its libraries** include WebEngage, AdTrace, Sentry, Firebase (Google), Huawei's push service, Mapbox (maps), ML
   Kit (text and barcode recognition) and NFC card emulation.

On this phone Blu held the network, NFC, biometrics, start at boot, the advertising ID and push messages. It asked
for the camera, microphone, location, contacts and storage, and none was granted, so Android would have refused any
read of location or contacts during the test.

## What it means for Blu's users

- Anything copied before opening Blu, a password or a one-time code among them, can be read by it, and on Android 11
  or older nothing tells the user.
- WebEngage and AdTrace learn at least when the app is opened, and from which network address; what each receives
  was not read.
- Development hosts and a development crash-reporting setting in a release build are a sign of how the build is
  made. Whether they carry any risk for the user was not checked.

## What users can do

- Before opening Blu, copy something harmless, so that nothing sensitive is left in the clipboard; some keyboards
  can also clear it. On Android 12 and later, watch for the short message Android shows when an app reads what
  another app copied.
- Keep the camera, location and contacts refused unless a feature you use needs them; Android asks again when it does.
- Reset or delete the phone's advertising ID in Android's settings. Where it sits varies with the Android version
  and the maker: Google's help pages name Google, then Ads, and Privacy, then Ads. Deleting it, not only resetting
  it, is offered on newer phones with Google Play services.
- Install the app from the bank's own channel and keep it updated.

## The maker's answer

Not asked, as ADR 0064, decision 1 says. An answer from the bank, if it gives one, will be quoted here.

## What was not checked

- Blu's traffic after signing in, and what any connection carried.
- Versions other than 3.11.0.40, including 3.12.0.43.
- Whether the code that reads device identifiers, location or contacts is ever called, and by whom.
- Its signing certificate against one the bank publishes.
- What the `ir0` part of WebEngage's host names means.

The evidence is the project's private lab record of 2026-11-12. The findings rest on one phone, one version and one
day.
