---
title: "Stalkerware-App Catwatchful legt Daten von den Telefonen von 26.000 Opfern offen"
date: 2025-07-02
categories: ["spyware", "flaws"]
params:
  head: "Stalkerware Catwatchful legt Daten von 26.000 Opfern offen"
  source: "TechCrunch"
  link: "https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/"
  source2: "Eric Daigle (the researcher)"
  link2: "https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/"
  what: "Ein Forscher fand eine Schwachstelle, durch die etwa 62.000 Kunden-Logins dieser versteckten Android-App offenlagen. Die App greift Fotos, Nachrichten, Standort und Live-Audio ab. TechCrunch berichtete von Telefondaten von etwa 26.000 Opfern und nannte es mindestens die fünfte Spyware-Operation mit einem Datenleck in jenem Jahr."
  why: "Diese Apps verstecken sich auf dem Telefon, und die privaten Daten, die sie abgreifen, können dann von den eigenen Servern des Anbieters abfließen."
  disputed: "Der Anbieter vermarktet sie als Software zur Überwachung von Kindern. Der Betreiber antwortete TechCrunch nicht."
---

## Hintergrund

Stalkerware ist Spyware, die jemand mit physischem Zugang zu einem Telefon darauf installiert, oft um den Ehepartner oder die Partnerin ohne deren Zustimmung zu überwachen. TechCrunch merkt an, dass solche Apps in den App-Stores verboten sind und diese Art nicht einvernehmlicher Überwachung illegal ist. Catwatchful gibt sich als App zur Kinderüberwachung aus, doch die eigene Website versprach, sie sei „unsichtbar“ und „nicht erkennbar“.

## Was geschah

Am 9. Juni 2025 eröffnete Eric Daigle, ein Sicherheitsforscher in Kanada, ein kostenloses Testkonto bei Catwatchful und untersuchte, wie der Dienst funktionierte. Fotos, Audioaufnahmen und andere Daten der Opfer wurden in Firebase von Google gespeichert, während die Kontoinformationen über eine separate Web-API des Betreibers selbst liefen. Diese API hatte eine SQL-Injection-Lücke. Darüber konnte Daigle die gesamte Kundentabelle lesen: die im Klartext gespeicherten E-Mail-Adressen und Passwörter von etwa 62.000 Catwatchful-Konten. Er schrieb, dies habe die Kontrolle über jedes Konto des Dienstes ermöglicht.

Er gab den Befund an TechCrunch weiter. TechCrunch sah eine Kopie der Datenbank von Anfang Juni, die E-Mail-Adressen und Passwörter von mehr als 62.000 Kunden und Telefondaten von etwa 26.000 Geräten der Opfer enthielt, einige Datensätze reichten bis 2018 zurück. Es veröffentlichte seinen Bericht am 2. Juli 2025, am selben Tag wie Daigles Beitrag, und nannte Catwatchful mindestens die fünfte Spyware-Operation in jenem Jahr, deren Daten abgeflossen waren.

TechCrunch installierte die Spyware auf einem virtuellen Android-Gerät ohne echte Daten und bestätigte, dass die Daten des Telefons in eine von der Operation genutzte Firebase-Instanz hochgeladen wurden. Nachdem TechCrunch Google Kopien der Schadsoftware gegeben hatte, erklärte Google, es habe Google Play Protect Schutzmaßnahmen hinzugefügt, das nun Nutzer warnt, wenn es Catwatchful oder dessen Installer erkennt. Auf die Frage nach Firebase sagte Google am 25. Juni, es prüfe den Fall; zum Zeitpunkt der Veröffentlichung waren die Daten weiterhin dort gespeichert. Das Unternehmen, das die API hostete, sperrte das Konto des Betreibers, was den Dienst kurz stoppte, doch er kehrte bei einem anderen Host zurück. Daigle berichtet, dass am 27. Juni ein Filter gegen die SQL-Injection eingerichtet wurde. TechCrunch gab eine Kopie der Datenbank an den Benachrichtigungsdienst für Datenlecks Have I Been Pwned.

## Wer betroffen ist

Die App läuft auf Android. TechCrunch berichtet, dass die meisten kompromittierten Geräte in Mexiko, Kolumbien, Indien, Peru, Argentinien, Ecuador und Bolivien standen, in dieser Reihenfolge. Die Spyware greift Fotos, Nachrichten und den Echtzeitstandort der Opfer ab und kann über das Mikrofon mithören und die Front- und Rückkamera verwenden.

## Was man tun kann

TechCrunch rät, vor dem Handeln einen Sicherheitsplan zu erstellen, da das Deaktivieren von Spyware die Person alarmieren kann, die sie installiert hat, und verweist für Hilfe auf die Coalition Against Stalkerware. Es berichtet, dass Catwatchful, auch wenn es versteckt ist, sichtbar gemacht werden kann, indem man 543210 in das Tastenfeld der Telefon-App eingibt und auf Anrufen drückt: Ist es installiert, erscheint die App auf dem Bildschirm. TechCrunch verlinkt außerdem seinen allgemeinen Leitfaden zum Finden und Entfernen von Android-Spyware. Google Play Protect warnt inzwischen vor Catwatchful und dessen Installer.

## Was umstritten oder unbekannt ist

Der Anbieter vermarktet die App als Software zur Kinderüberwachung. Die Person, die TechCrunch als Betreiber des Dienstes identifizierte, öffnete dessen E-Mails, antwortete aber nicht, und TechCrunch sah kein klares Anzeichen dafür, dass Kunden über das Datenleck informiert würden.

## Quellen

- TechCrunch, [Data breach reveals Catwatchful 'stalkerware' is spying on thousands of phones](https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/), 2. Juli 2025.
- Eric Daigle, [Taking over 60k spyware user accounts with SQL injection](https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/), 2. Juli 2025.
