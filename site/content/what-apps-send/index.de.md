---
title: "Was senden die Apps auf meinem Telefon, und an wen?"
description: "So sehen Sie unter Android ohne Root, wie viel jede App sendet, wohin sie sich verbindet und welche Tracker sie enthält, und was Ihnen kein Tool sagen kann."
---

Auf einem gewöhnlichen Android-Telefon können Sie ohne Root drei Dinge über eine App herausfinden: wie viel sie
sendet, wohin sie sich verbindet und welche bekannten Tracker in ihrem Code stecken. Was Sie meist nicht sehen können,
ist der Inhalt. Fast alles, was eine App sendet, ist verschlüsselt, und das schützt auch Sie.

Diese Seite sagt, wie Sie jedes der drei sehen, mit Android allein, mit Datapavan oder mit anderen Tools, und was die
Antworten bedeuten. Geprüft am 23. Dezember 2026. Wenn hier etwas falsch oder veraltet ist, [sagen Sie es
uns](https://github.com/visadahyu/datapavan/issues).

## Wie viel: Ihr Telefon zählt schon mit

Android zählt, was jede App über mobile Daten und WLAN verbraucht. Öffnen Sie in den Einstellungen die Seite der App
und suchen Sie nach ihrer Datennutzung; wie sie genau heißt, hängt vom Hersteller des Telefons ab. Dort steht eine
einzige Menge und wie viel davon im Hintergrund anfiel, aber nicht getrennt, was gesendet und was empfangen wurde.

[Datapavan Basic](../) liest dieselbe Zählung, sobald Sie ihm den Zugriff auf Nutzungsdaten geben, und zeigt, was jede
App in den letzten 7 oder 30 Tagen **gesendet** und was sie empfangen hat. Es kann auch eine einzelne Aktivität
prüfen: Es liest die Zählung, Sie nutzen die App, und es liest die Zählung erneut.

Die Zählung hat eine Lücke: Eine Datei, die der Download-Dienst von Android selbst für eine App holt, und die
Benachrichtigungen, die über den Push-Dienst des Telefons ankommen, können stattdessen bei einer System-App mitgezählt
werden.

Eine große Zahl ist kein Beweis für irgendetwas. Eine Fotosicherung sendet viel, weil Sie es so wollten. Diese Fälle
sind einen zweiten Blick wert:

- eine App, die viel gesendet hat, während Sie nur geschaut oder gescrollt haben;
- eine App, die Sie seit Monaten nicht geöffnet haben und die trotzdem noch sendet;
- eine App, deren Aufgabe überhaupt kein Internet braucht.

## An wen: ein VPN, das auf dem Telefon bleibt

Android hat keinen Bildschirm, der zeigt, wohin sich eine App verbindet. Eine andere App kann es zeigen, indem sie den
VPN-Platz des Telefons belegt und den Datenverkehr vom Telefon selbst aus weiterleitet, ohne einen Server dazwischen.
So arbeitet Datapavan Advanced, und ebenso arbeiten TrackerControl, PCAPdroid, NetGuard und RethinkDNS. [Sie
unterscheiden sich darin, was sie damit tun](../compare/).

Sie sehen dann den Namen oder die Adresse jedes Servers und wann sich die App verbunden hat, und in den meisten dieser
Tools auch, wie viel übertragen wurde. Drei Grenzen:

- **Nur ein VPN gleichzeitig.** Android führt nur eines aus, daher ist Ihr gewohntes VPN währenddessen aus, es sei
  denn, das Tool kann Ihre Apps darüber leiten.
- **Apps können erkennen, dass ein VPN an ist,** und einige wenige funktionieren dann nicht.
- **Der Name eines Servers ist ein Hinweis, keine Antwort.** Viele Unternehmen mieten dieselben großen Clouds, und ein
  Unternehmen kann Server aus guten wie aus schlechten Gründen betreiben.

## Welche Tracker: was im Code steckt

Viele Apps enthalten Code von Werbe- und Analyseunternehmen. Er trägt Namen, die ein Scanner erkennen kann. Datapavan
Basic liest den Code der Apps auf Ihrem Telefon und gleicht ihn mit der Liste von
[εxodus](https://exodus-privacy.eu.org/) und einer eigenen Liste ab. εxodus selbst veröffentlicht
[Berichte](https://reports.exodus-privacy.eu.org/) zu vielen Apps, sodass Sie nachsehen können, bevor Sie
installieren.

Ein Tracker im Code ist noch kein Tracker bei der Arbeit: Vielleicht läuft er nie. Und einer, der umbenannt oder erst
später geladen wird, wird übersehen. Nichts zu finden ist kein Beweis, dass nichts da ist.

## Was Ihnen ein Tool nicht sagen kann

Kein Tool, das den Datenverkehr verschlüsselt lässt, kann sagen: „Diese App hat Ihre Kontakte gesendet.“ Es sieht, dass etwas
gesendet wurde, wie viel, wann und wohin. Datapavan entschlüsselt den Datenverkehr nie. Manche Tools können das, bei manchen
Apps, mit zusätzlichen Schritten, die den Schutz des Telefons verringern, solange sie wirken; das ist Arbeit für Menschen,
die Apps testen.

Sie können trotzdem von der anderen Seite ansetzen: **Nehmen Sie einer App weg, was sie lesen darf.** Eine App, der
Ihre Kontakte, Ihr Standort oder Ihr Mikrofon nie erlaubt wurden, kann sie auf diesem Telefon nicht lesen. Damit ist
nicht alles abgedeckt. Ihre IP-Adresse verrät weiterhin ungefähr, wo Sie sind, und Menschen, die Ihre Nummer haben,
teilen vielleicht ihre Kontakte mit demselben Unternehmen.

## Ein Beispiel von unserem eigenen Telefon

An einem Tag im November 2026 haben wir uns auf dem eigenen Telefon des Projekts ein paar Minuten lang eine Version
der App einer Bank angesehen. Beim Öffnen las sie die Zwischenablage, in der noch ein kopiertes Passwort oder ein
kopierter Code stehen kann. Während der Nutzung verband sie sich mit dem Server der Bank und außerdem mit zwei
Marketingdiensten. Die Verbindungen waren verschlüsselt, daher wissen wir nicht, was sie übertrugen. [Der vollständige
Befund](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md) sagt, wie gemessen wurde und
was nicht geprüft wurde.

Das kann Ihnen ein solcher Blick geben: kein Geheimnis, das auf dem Weg nach draußen abgefangen wird, sondern ein Bild davon,
wer etwas von der App erhält.

## Wo Sie anfangen können

1. **Nehmen Sie einer App weg, was sie nicht braucht:** das Mikrofon, die Kamera, den Standort, die Kontakte. Wenn
   danach etwas nicht mehr funktioniert, das Sie nutzen möchten, erlauben Sie genau diesen Zugriff in den
   Einstellungen wieder.
2. **Entfernen Sie die Apps, die Sie vergessen haben.** Sie können noch Berechtigungen haben und Daten verbrauchen.
3. **Sehen Sie nach, wie viele Daten die übrigen verbraucht haben,** und zwar in den letzten 30 Tagen, und beginnen Sie oben
   in der Liste.
4. **Bei den wenigen, die Ihnen Rätsel aufgeben, sehen Sie nach, wohin sie sich verbinden,** einen Tag lang bei gewöhnlicher
   Nutzung.
5. **Dann entscheiden Sie:** Behalten Sie die App, schalten Sie ihre Hintergrunddaten in den Einstellungen ab,
   blockieren Sie ihre Tracker oder nutzen Sie stattdessen ihre Website.
