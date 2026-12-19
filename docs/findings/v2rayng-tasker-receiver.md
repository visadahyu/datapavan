# v2rayNG: in its source, any app on the phone can stop or start its VPN through its Tasker receiver

- **Published:** 2026-12-19, under [ADR 0064](../decisions/0064-findings-in-other-makers-apps.md). The flaw was
  already public, with the maker's answer, in
  [pull request #6206](https://github.com/2dust/v2rayNG/pull/6206) (opened on 2026-09-07 by another contributor), so
  no private report was needed. This page states its current state in the latest source.
- **App:** v2rayNG, by 2dust, package `com.v2ray.ang`, from its public repository
  [`2dust/v2rayNG`](https://github.com/2dust/v2rayNG). Google Play's web store answered "not found" for its package on
  2026-11-13 and again on 2026-12-19.
- **Versions read:** the repository's `master` at commit
  [`c149b06`](https://github.com/2dust/v2rayNG/commit/c149b06cdcc7b548e83e2146be3cf268db8442b0) of 2026-12-18, which
  is the pre-release 2.4.7; and the latest full release, 2.3.15 of 2026-11-01, whose tag is commit
  [`57907cf`](https://github.com/2dust/v2rayNG/commit/57907cf354d9769200ed4717b4430d605abe0952). The project also read
  the shipped manifest of release 2.3.14 in November 2026, with the same result.
- **Method:** reading the maker's public source on 2026-12-19, through GitHub's API. The effect was not tested on a
  phone.

## What was found

At `c149b06`:
- The app's manifest declares the receiver `com.v2ray.ang.receiver.TaskerReceiver` with `android:exported="true"`,
  for the Locale/Tasker plug-in action `com.twofortyfouram.locale.intent.action.FIRE_SETTING`, and no
  `android:permission`
  ([`AndroidManifest.xml`, lines 393 to 401](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/AndroidManifest.xml#L393-L401)).
- The receiver reads a switch and a profile from the broadcast. With the switch off it stops v2rayNG's service; with
  it on, it starts the selected profile, or another saved profile named by its identifier
  ([`TaskerReceiver.kt`, lines 21 to 41](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/receiver/TaskerReceiver.kt#L21-L41)).
  It does not check who sent the broadcast.

So, in the source, any app installed on the phone, with no permission of its own, can send that broadcast and turn
v2rayNG's VPN off, or on; this was not tried on a phone. The receiver's code was last changed on 2026-07-31, and the release 2.3.15 declares it the same way
([its manifest, lines 328 to 336](https://github.com/2dust/v2rayNG/blob/57907cf354d9769200ed4717b4430d605abe0952/V2rayNG/app/src/main/AndroidManifest.xml#L328-L336)).

## What it means for v2rayNG's users

- **Another app can silently turn the VPN off.** The user's apps then connect directly, without the VPN, unless
  Android's "Block connections without VPN" stops them. For people who rely on v2rayNG to stay safe, that is the risk.
- **Another app can also start it,** or switch it to another saved profile if it knows the profile's identifier.
- The pull request's author wrote that a confidential report, whose source was not disclosed, says two
  government-affiliated apps in Russia already detect v2rayNG and send it the stop command; the pull request itself
  says its own reproduction shows the mechanism, not who uses it. The project has seen no evidence of such use.

## What users can do

- In Android's VPN settings (on many phones Network, then VPN, then the gear beside v2rayNG; the place varies by
  maker), turn on "Always-on VPN" and "Block connections without VPN". Android built them so that apps cannot connect while no VPN is up. Whether they hold when
  v2rayNG is stopped this way was not tested.
- Watch for the VPN's key icon and v2rayNG's notification: when they disappear, the VPN is off.
- Install apps only from sources you trust.

## The maker's answer

On 2026-09-11, 2dust answered pull request #6206, in Chinese. In the project's reading: thanks, but although the
change is for security, it adds an artificial restriction that is not wanted; few users use automation, and the change
would leave users who do not understand it unable to use it. 2dust closed the pull request without merging it on
2026-11-28. A separate report about another exported component,
[issue #6231](https://github.com/2dust/v2rayNG/issues/6231), was closed as not planned on 2026-12-07.

## What was not checked

- The effect on a phone: that a broadcast from an ordinary app stops the VPN on current Android, that "start" works
  from the background on Android 12 and later, and whether "Block connections without VPN" holds traffic when v2rayNG
  is stopped this way.
- Forks of v2rayNG, which may carry the same receiver.
