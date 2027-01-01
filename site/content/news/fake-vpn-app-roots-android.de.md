---
title: "Falsche VPN-App für Android kann Telefone ohne die Korrektur vom November ganz übernehmen, sagt Kaspersky"
date: 2026-12-30
categories: ["malware", "vpns", "flaws"]
params:
  head: "Falsche VPN-App kann Android-Telefone übernehmen: Kaspersky"
  source: "Kaspersky"
  link: "https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android"
  source2: "Android Security Bulletin"
  link2: "https://source.android.com/docs/security/bulletin/2026/2026-11-01"
  what: "Kaspersky berichtete am 30. Dezember, dass Menschen auf der Suche nach einer VPN-App eine gefälschte von Phishing-Seiten heruntergeladen haben, als APK-Datei. Laut dem Unternehmen können Angreifer mit der App die privaten Schlüssel von Krypto-Wallets stehlen, den Bildschirm sehen, Kamera und Mikrofon nutzen, SMS lesen und die installierten Apps auflisten. Auf Geräten, auf denen eine von Google im November behobene Lücke noch offen ist, könnten sie Root-Zugriff erlangen, die höchste Stufe der Kontrolle. Kaspersky nennt weder den Namen der App noch die Zahl der betroffenen Geräte."
  why: "Mit Root-Zugriff können die Angreifer dem Gerät Befehle geben, ohne dass der Besitzer etwas antippt oder bestätigt. Die Lücke, CVE-2026-43284, ist auf Android-Geräten mit dem Sicherheitspatch-Level vom 5. November 2026 oder später behoben. Harmlos wird die App auf einem aktualisierten Telefon dadurch nicht: Laut Kaspersky können die Angreifer auch über jede App, die der Besitzer öffnet, eine falsche Anmeldeseite legen, um an ein Passwort zu kommen."
  disputed: "Der Bericht stammt allein von Kaspersky, das Schutz vor solchen Apps verkauft. Er sagt nicht, in welchen Ländern die App gefunden wurde, ob Geld gestohlen wurde oder wer dahintersteckt. ESET beschrieb am 17. Dezember eine andere Android-App, die dieselbe Lücke nutzt, GhostBroker; keine der beiden Firmen stellt eine Verbindung her."
---

## Hintergrund

Eine APK ist die Datei, aus der Android eine App installiert. Wer sie von einer Website herunterlädt, verzichtet auf die Prüfungen eines App-Stores.

Ein Telefon zu rooten heißt, die Kontrolle über das ganze System zu erlangen, vorbei an den Schranken, die eine App von den Daten anderer fernhalten. Google stuft die hier genutzte Lücke als schwerwiegend ein; sie liegt in dem Teil des Android-Kerns, der für das Netzwerk zuständig ist.

## Was geschah

Am 30. Dezember 2026 veröffentlichte Kaspersky eine kurze Warnung mit Bildern einiger der Phishing-Seiten, auf Englisch und Spanisch. Menschen gelangten dorthin, als sie nach einer VPN-App suchten.

Auf einem Gerät ohne die Korrektur könnten die Angreifer laut Kaspersky über die Lücke Root-Zugriff erlangen und dann die Befehlszeile von Android nutzen, ein Werkzeug, das geschriebene Befehle annimmt. Mit den privaten Schlüsseln einer Krypto-Wallet könnten sie das Geld daraus abziehen.

**Dieselbe Lücke in einer anderen App.** GhostBroker, am 17. Dezember von ESET beschrieben, kam von einer falschen Anlageplattform und nutzte diese Lücke zusammen mit einer zweiten. Die App, die Kaspersky beschreibt, gibt sich als VPN aus, und Kaspersky nennt nur die eine Lücke. Dass beide zusammengehören, sagt keine der Firmen.

## Wer betroffen ist

Menschen, die von einer dieser Seiten eine VPN-App installiert haben, auf jeder Art von Android-Gerät. Root-Zugriff ist dort möglich, wo die Lücke noch offen ist. Sicherheitsupdates erreichen die Telefone zu verschiedenen Zeiten, und ältere Modelle bekommen sie womöglich gar nicht, merkt VPNCompare an.

## Was man tun kann

- Den Stand des Sicherheitspatches prüfen. Auf vielen Telefonen steht er unter „Einstellungen“, „Über das Telefon“, „Android-Version“ in der Zeile „Android-Sicherheitsupdate“; die Namen unterscheiden sich je nach Hersteller. Der 5. November 2026 oder später enthält die Korrektur. Der Stand vom 1. November allein garantiert sie nicht.
- Apps nur aus vertrauenswürdigen Quellen installieren und keine Links antippen, bei denen man unsicher ist, rät Kaspersky. Für VPNs formuliert es VPNCompare so: aus Google Play oder über einen Link auf der eigenen Website des Anbieters, deren Adresse man sorgfältig geprüft hat, statt über den ersten Download-Knopf in den Suchergebnissen.
- Wo Google Play gesperrt ist, bleibt die eigene Website des Anbieters. Was zu tun ist, wo auch diese gesperrt ist, sagt keine der beiden Quellen. Eine über die Suche gefundene Download-Seite ist kein Ersatz: Genau so kam die falsche App zu den Menschen.
- Wer kürzlich ein VPN von einer unbekannten Website installiert hat, sollte es entfernen und eine Sicherheitsprüfung laufen lassen, rät VPNCompare. Gibt es Anzeichen, dass das Telefon übernommen wurde, nennt es das Zurücksetzen auf Werkseinstellungen die sicherere Wahl.
- Es rät auch, das Geld einer Krypto-Wallet in eine neue Wallet zu übertragen, die auf einem anderen Gerät angelegt wurde, und wichtige Passwörter ebenfalls von einem anderen Gerät aus zu ändern.

## Was umstritten oder unbekannt ist

Der Text von Kaspersky nennt nicht, unter welchem Namen die App auftrat; man kann sein Telefon also nicht dem Namen nach absuchen. Er sagt nicht, ob die App je in einem Store war, ob sie als VPN funktioniert oder ob das Entfernen genügt, um einen Angriff zu beenden.

Die Lücke selbst steht außer Zweifel: Sie steht im Bulletin von Google, und ESET fand sie in GhostBroker genutzt. VPNCompare, von dem die Ratschläge oben stammen, gibt an, dass es an Links auf seiner Website, die VPNs empfiehlt, Provision verdienen kann.

## Quellen

- Kaspersky, [Kaspersky finds a backdoor in a fake VPN app for Android](https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android), 30. Dezember 2026.
- Android Open Source Project, [Android Security Bulletin, November 2026](https://source.android.com/docs/security/bulletin/2026/2026-11-01), 2. November 2026, aktualisiert am 22. Dezember 2026.
- VPNCompare, [Fake Android VPN App Can Take Over Phones and Steal Crypto Keys, Kaspersky Warns](https://www.vpncompare.co.uk/fake-android-vpn-app-kaspersky-warning/), 31. Dezember 2026.
- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17. Dezember 2026.
- Google, [Check & update your Android version](https://support.google.com/android/answer/7680439), gelesen am 1. Januar 2027.
