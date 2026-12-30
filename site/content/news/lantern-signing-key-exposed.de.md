---
title: "Lantern VPN: Signaturschlüssel der Android-App offengelegt"
date: 2026-12-23
categories: ["vpns", "flaws"]
params:
  source: "Lantern (GitHub)"
  link: "https://github.com/getlantern/lantern/pull/9435"
  source2: "Privacy Affairs"
  link2: "https://www.privacyaffairs.com/lantern-vpn-data-breach/"
  what: "Der Schlüssel, mit dem die Android-App von Lantern, einem VPN zum Umgehen von Internetzensur, signiert wird, wurde bei einem Einbruch im Dezember offengelegt, wie die eigenen Notizen der Entwickler auf GitHub zeigen. Weder Privacy Affairs noch The Hacker News haben Anzeichen dafür gefunden, dass jemand damit ein gefälschtes Lantern erstellt hat. Ein neuer Android-Schlüssel wird bisher nur für Uploads zu Google Play verwendet. Die APK-Dateien zum direkten Herunterladen bleiben vorerst beim offengelegten, weil installierte Apps erst lernen müssen, einen anderen zu akzeptieren. Auch E-Mail-Adressen von Nutzern sollen kopiert worden sein; das stützt sich aber auf die Zusammenfassung einer E-Mail von Lantern durch einen Forennutzer, die Privacy Affairs wiedergibt, ohne die E-Mail selbst gesehen zu haben."
  why: "Android nimmt ein Update nur an, wenn es mit demselben Schlüssel signiert ist wie die bereits installierte App. Wer den offengelegten Schlüssel hat, könnte ein gefälschtes Lantern signieren, das ein Telefon für ein echtes Update einer mit diesem Schlüssel signierten Version halten würde. Bis Lantern auf einen neuen Schlüssel umgestellt hat, beweist eine passende Signatur wenig, und es kommt darauf an, woher die Datei stammt."
  disputed: "Bis zum 29. Dezember hatte Lantern keinen öffentlichen Bericht zu dem Vorfall veröffentlicht, schreibt The Hacker News. Wer eingebrochen ist, ist nicht bekannt. Der Speicher für die Downloads von Lantern war laut der Notiz eines Entwicklers bis zum 19. Dezember offenbar für alle beschreibbar; eine veränderte Datei wurde nicht festgestellt, und die Prüfung der in dieser Zeit ausgelieferten Dateien steht auf der Liste der Entwickler."
---

## Hintergrund

Der Code von Lantern wird öffentlich auf GitHub entwickelt, deshalb lassen sich die Aufräumarbeiten nach dem Einbruch dort verfolgen.

Wer eine Android-App herstellt, signiert jede Version mit einem geheimen Schlüssel. Kommt ein Update an, vergleicht das Telefon dessen Signatur mit der der installierten App und lehnt das Update ab, wenn beide nicht zusammenpassen.

## Was geschah

**Der Einbruch.** In einer Notiz vom 21. Dezember steht, dass ein Angreifer in jenem Monat einen Speicher mit Geheimnissen von Lantern ausgelesen hatte. Darin lag der Schlüssel für die Linux-Pakete; er wurde am 21. Dezember ersetzt.

**Der Android-Schlüssel.** Am 23. Dezember schrieb ein Entwickler, dass auch der Android-Veröffentlichungsschlüssel offengelegt wurde. Seit diesem Tag nimmt Google Play Uploads von Lantern nur noch mit einem neuen Schlüssel an. Die Änderung betrifft allein diese Uploads, schreibt The Hacker News. Die APKs zum direkten Herunterladen sind weiter mit dem offengelegten signiert: Die Update-Funktion in der App weist jeden anderen Schlüssel ab, ein plötzlicher Wechsel würde diese Nutzer also von Updates abschneiden. Für den Umstieg auf einen neuen Schlüssel braucht es laut der Notiz einen eigenen Schritt. Privacy Affairs und The Hacker News haben die Testversion vom 27. Dezember geprüft; sie trug noch die alte Signatur.

**Der Download-Speicher.** Eine andere Notiz besagt, dass der Online-Speicher mit den Installationsdateien von Lantern bis zum 19. Dezember offenbar für alle beschreibbar war. Jemand, der nicht angemeldet war, sperrte diesen Schreibzugriff an diesem Tag. Die Notiz bringt das nicht mit dem Einbruch in Verbindung. Am 28. Dezember verglich Privacy Affairs die acht aktuellen Installationsdateien auf der Website von Lantern mit den Kopien auf GitHub und fand sie identisch. Das könne nicht zeigen, was der Speicher früher ausgeliefert hat, fügt Privacy Affairs hinzu.

**Die Nutzerdaten.** Laut der Zusammenfassung des Forennutzers kam der Angreifer am 15. und 16. Dezember über den Computer eines Beschäftigten hinein, und Lantern bemerkte es am 18. Dezember. Kopiert worden sein sollen E-Mail-Adressen, Konto-IDs, der Abo-Status, Spracheinstellungen und das Datum der ersten und der letzten Nutzung. Passwörter, Zahlungsdaten oder den Browserverlauf nennt die Zusammenfassung nicht unter den kopierten Daten.

## Wer betroffen ist

Menschen, die Lantern auf Android haben; die Ratschläge unten gelten für sie alle. Laut der Notiz von Lantern bleiben die APKs zum direkten Herunterladen, die man von der Website von Lantern oder von GitHub holt und selbst installiert, beim offengelegten Schlüssel. The Hacker News fand in den Notizen keinen offengelegten Signaturschlüssel für Windows, macOS oder iOS.

Stimmt die Zusammenfassung, sind auch Menschen betroffen, die Lantern eine E-Mail-Adresse gegeben haben. Die kostenlose Version funktioniert ohne Konto, schreibt Privacy Affairs.

## Was man tun kann

Privacy Affairs rät zu Folgendem, und The Hacker News sagt bei den ersten beiden Punkten dasselbe:

- Lantern und seine Updates nur von einer offiziellen Stelle beziehen: Google Play, lantern.io oder die Seite von Lantern auf GitHub.
- Keine Lantern-APK aus einem Chat, einer E-Mail oder von einer Filesharing-Seite installieren, auch wenn das Telefon sie als Update annimmt.
- Nicht auf Links in E-Mails über Lantern klicken. Laut der Zusammenfassung enthält die echte E-Mail keine, und Lantern fragt nie per E-Mail nach Passwörtern oder Zahlungsdaten.
- Wem eine Verbindung zu Lantern gefährlich werden kann, der kann dessen E-Mails löschen, auch die Benachrichtigung über den Einbruch, und den Papierkorb leeren. Das ist Berichten zufolge der Rat von Lantern selbst. Es hilft, wenn jemand das Postfach oder das Telefon durchsucht, streicht aber niemanden von einer kopierten Liste.

Eine Prüfung, die Signaturen vergleicht, auch die von Datapavan, kann eine mit diesem Schlüssel signierte Fälschung allein am Schlüssel nicht von der echten App unterscheiden.

## Was umstritten oder unbekannt ist

Was aus der Nutzerdatenbank entnommen wurde, ist nur aus der Zusammenfassung des Forennutzers bekannt, die keine Zahl der Betroffenen nennt. Privacy Affairs sagt, es gebe keine Belege dafür, dass eine Regierung die Liste hat.

Ob Lantern die älteren Download-Dateien geprüft hat, ist nicht bekannt. Privacy Affairs weiß von keiner veränderten Kopie. Menschen mit hohem Risiko, die Lantern vor dem 19. Dezember von dessen Website installiert haben, rät Privacy Affairs, ein anderes Werkzeug zu nutzen, bis Lantern sich dazu äußert.

## Quellen

- Lantern, [android: sign the Play bundle with the new upload key](https://github.com/getlantern/lantern/pull/9435), 23. Dezember 2026.
- Privacy Affairs, [Lantern VPN Breach: App Signing Key Exposed, Users Told Emails Were Taken](https://www.privacyaffairs.com/lantern-vpn-data-breach/), 28. Dezember 2026.
- The Hacker News, [Lantern VPN Breach Exposed Android and Linux Signing Keys, Direct APK Downloads Still Use One](https://thehackernews.com/2026/12/lantern-vpn-breach-exposed-android-and.html), 29. Dezember 2026.
- Lantern, [ci: publish releases to S3 via a GitHub OIDC role](https://github.com/getlantern/lantern/pull/9430), 21. Dezember 2026.
- Lantern, [feat: ship the apt keyring with the old and new repo signing keys](https://github.com/getlantern/lantern-server-manager/pull/37) und [feat: trust only the new repo signing key](https://github.com/getlantern/lantern-server-manager/pull/38), 21. Dezember 2026.
- Android Developers, [Sign your app](https://developer.android.com/studio/publish/app-signing), gelesen am 30. Dezember 2026.
