---
title: "Govee Home app: one key could open any account"
date: 2026-12-17
categories: ["data", "flaws"]
params:
  source: "Sammy Azdoufal"
  link: "https://github.com/xn0tsa/make-yourself-at-home"
  source2: "The Verge"
  link2: "https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks"
  what: "Every copy of Govee Home, the Android app for Govee's smart lights and appliances, carried the same secret key, and with it a stranger could act as any user, the researcher Sammy Azdoufal reported on 17 December. He counted 14.8 million accounts with 37.6 million devices, among them heaters and kettles, and found home coordinates stored for 399,025 accounts. Separately, the four-digit code for resetting a password could be guessed without limit. Govee closed both holes on its servers, on 5 and 16 November according to the CVE records, and says that it has found no evidence of misuse."
  why: "An app is in everyone's hands, so a secret that is the same in every copy is not a secret. What lay behind it was more than lamps: a timer that switches the lights on at sunset had stored where the home is, to about a metre, Azdoufal says. Updating the app is not what fixed the two holes, since the fix was made on the server. It does not undo what a stranger may have left in an account before, such as shared access to a device."
  disputed: "The numbers are the researcher's own. He writes that Govee's tracker listed every finding as resolved on 14 December and that he tested two of the fixes himself. Govee told The Verge that work on the remaining findings goes on and that the fixes should be fully in place by the end of the first quarter of 2027."
---

## Background

Govee is a brand of the Chinese company Shenzhen Intellirocks. It sells smart lights and, as GoveeLife, appliances such as heaters, kettles and humidifiers. All of them are run from one app through one cloud service.

When a person signs in, the server gives the app a signed pass, called a token, which the app then shows with each request. The signature proves something only if the key that makes it stays on the server.

## What happened

**The key.** Azdoufal found the signing key inside the app, the same for every user. With it, he writes, anyone could make a valid pass for any account, read the names of its devices, its Wi-Fi networks and its room layouts, and control the devices.

**The reset code.** To reset a password, the app asked for a four-digit code sent by email. Azdoufal entered 9,801 wrong codes on his own account and was never locked out. Knowing someone's email address was enough to try.

**The tests.** Two journalists of The Verge agreed to let him try on their devices. From Spain he wrote words on the lights of one, switched on an empty kettle and opened the water through a timer on a garden tap. The Verge says that they got no message when their devices were shared with his account.

He first wrote to Govee on 3 October and sent the full report on 2 November. The forged passes stopped working on 5 November. Govee paid him a reward of $26,900.

## Who is affected

People with a Govee Home account. The CVE record names the Android app up to version 7.6.21, but says that a session could be forged for any account.

By Azdoufal's count the devices include 7.97 million smart bulbs, 1.55 million smart plugs, 282,680 heaters and 82,550 kettles.

## What a person can do

Nothing has to be installed for the two fixes above. Azdoufal advises owners to check what may have been left behind:

- Open the sharing settings of each device and remove any account that is not known. A share gives control of the device.
- Delete automations and scenes that one did not create.
- Unlink Alexa, Google and IFTTT if they are not in use.
- Use an email address for the Govee account that is used nowhere else.
- With a Govee water timer, check its schedules and who it is shared with.
- Do not leave a GoveeLife kettle empty, plugged in and connected when nobody is there. Unplug it before leaving home.

Malwarebytes also advises a password of its own for the account, and turning off precise location for smart home apps if the schedules work without it.

## What is disputed or not known

To measure the scale, Azdoufal scanned the whole directory of accounts. He says that he did it slowly and not to use the data. Govee says that it found no evidence that the flaws were exploited or that customer data was accessed without authorisation. It calls the key in the app an oversight in its development process.

The kettle is an open question. In Azdoufal's test, an empty one stayed on for more than 90 seconds in 8 of 18 runs, until he switched it off. Govee could not reproduce this and has another explanation, which he does not rule out. Since 19 November, he writes, Govee has limited repeated remote switching on and has lengthened the kettle's lockout after boiling dry from 30 seconds to an hour.

## Sources

- Sammy Azdoufal, [Make Yourself At Home](https://github.com/xn0tsa/make-yourself-at-home), 17 December 2026, with [the list of findings](https://github.com/xn0tsa/make-yourself-at-home/blob/main/FINDINGS.md).
- The Verge, [Your Govee smart Christmas lights could have given a hacker your home address](https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks), 17 December 2026.
- NVD, [CVE-2026-127225](https://nvd.nist.gov/vuln/detail/CVE-2026-127225), 17 December 2026.
- NVD, [CVE-2026-127226](https://nvd.nist.gov/vuln/detail/CVE-2026-127226), 17 December 2026.
- Malwarebytes, [A not-so-secret key exposed every Govee smart device on the planet](https://www.malwarebytes.com/blog/bugs/2026/12/a-not-so-secret-key-exposed-every-govee-smart-device-on-the-planet), 18 December 2026.
