---
title: "iOS 27.3.1 behebt eine Backup-Lücke, die womöglich für gezielte Angriffe auf iPhones genutzt wurde"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "iOS 27.3.1 behebt womöglich ausgenutzte iPhone-Lücke"
  source: "Apple"
  link: "https://support.apple.com/en-us/150281"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html"
  what: "Am 21. Dezember veröffentlichte Apple iOS 27.3.1 und iPadOS 27.3.1, die eine Lücke in der Backup-Komponente von iPhones und iPads beheben, die nach Angaben von Apple womöglich bereits für Angriffe auf bestimmte Personen genutzt wurde. Eine präparierte Datenbankdatei konnte das Gerät dazu bringen, Code eines Angreifers auszuführen (CVE-2026-145459). Dasselbe Update behebt einen Fehler bei der Prüfung von Zertifikaten, durch den jemand, der das Netzwerk kontrolliert, Datenverkehr abfangen könnte (CVE-2026-114015), und ein Leck, das Websites trotz eingeschaltetem Privat-Relay die IP-Adresse einer Person zeigen konnte (CVE-2026-145443)."
  why: "Mit der Zertifikatsprüfung stellt ein Telefon sicher, dass es mit der echten Website oder dem echten Dienst spricht; durch den Fehler könnte sich also jemand, der das Netzwerk kontrolliert, dazwischenschalten. Apple hat ihn auch für ältere Geräte behoben, in iOS und iPadOS 18.7.13, iPadOS 26.7.5 und iPadOS 17.7.12. Die Seiten zu diesen Versionen führen nur diese Korrektur auf, nicht die beiden anderen."
  disputed: "Apple sagt nicht, wer angegriffen wurde, von wem oder wie oft. The Hacker News schließt aus der Beteiligung von Citizen Lab an der Meldung der Backup-Lücke, dass Söldner-Spyware im Spiel sein könnte; Apple sagt das nicht. Dass der Zertifikatsfehler seit 2018 in Geräten steckt, ist die Schätzung eines einzelnen externen Forschers. Tommy Mysk, einer der beiden Forscher, denen Apple den Hinweis auf das Privat-Relay-Leck zuschreibt, sagt, 27.3.1 behebe es, die DNS-Einstellungen des Telefons könnten aber weiterhin nach außen gelangen."
---

## Hintergrund

Ein Zero-Day ist eine Lücke, die Angreifer genutzt haben, bevor es eine Korrektur gab. Apple sagt zu solchen Fällen wenig: Grundsätzlich äußert es sich zu einem Sicherheitsproblem erst, wenn es untersucht und eine Korrektur verfügbar ist.

TLS ist die Verschlüsselung, die den Datenverkehr von Websites und Apps unterwegs schützt. Sie wirkt nur, wenn das Telefon das Zertifikat prüft, den Nachweis, dass die Gegenseite die ist, für die sie sich ausgibt.

Privat-Relay gehört zum kostenpflichtigen Abonnement iCloud+. Es leitet den Datenverkehr von Safari über zwei Zwischenstationen, sodass Websites die IP-Adresse der Person nicht sehen.

## Was geschah

Am 21. Dezember 2026 veröffentlichte Apple drei Korrekturen in iOS 27.3.1 und iPadOS 27.3.1:

- **Die Backup-Lücke** (CVE-2026-145459) in einer Komponente namens MobileBackup. Die Verarbeitung einer präparierten SQLite-Datenbank, eines verbreiteten Dateiformats für App-Daten, konnte Code eines Angreifers ausführen. Apple sagt, ihm sei ein Bericht bekannt, wonach die Lücke in Versionen vor iOS 27.3 womöglich in „einem äußerst ausgeklügelten Angriff gegen bestimmte, gezielt ausgewählte Personen“ genutzt wurde. Als Entdecker nennt es Maddie Stone von OpenAI und Bill Marczak von Citizen Lab.
- **Der Zertifikatsfehler** (CVE-2026-114015) in der Komponente boringssl. Laut Apple kann ein Angreifer in einer privilegierten Netzwerkposition womöglich Datenverkehr abfangen. Alex Radocea, Gründer von Supernetworks, untersuchte die Korrektur: Ließ sich das erste Zertifikat, das die Website ausweist, nicht lesen, lief der Code weiter und akzeptierte es trotzdem.
- **Das Privat-Relay-Leck** (CVE-2026-145443) in WebKit, dem Unterbau von Safari. Eine Website konnte womöglich die IP-Adresse einer Person erfahren, obwohl Privat-Relay eingeschaltet war. Die Forscher Talal Haj Bakry und Tommy Mysk hatten dasselbe Leck gemeldet, das Apple in iOS 26.6.1 behob; The Hacker News schrieb am 15. Dezember, dass es mit iOS 27.3 zurückgekehrt sei.

Am 22. Dezember nahm die US-Cybersicherheitsbehörde CISA die Backup-Lücke in ihre Liste bekanntermaßen ausgenutzter Lücken auf. Laut The Hacker News haben zivile US-Bundesbehörden bis zum 25. Dezember Zeit, die Korrektur zu installieren.

## Wer betroffen ist

- Alle drei Korrekturen, in 27.3.1: iPhone 11 und neuer; iPad Pro 12,9 Zoll ab der 4. Generation, iPad Pro 11 Zoll ab der 2., iPad Air ab der 4., iPad ab der 9. und iPad mini ab der 6. Generation.
- Nur die Zertifikatskorrektur, in iOS und iPadOS 18.7.13: iPhone XS, XS Max und XR sowie iPad der 7. Generation.
- Nur die Zertifikatskorrektur, in iPadOS 26.7.5: iPad Pro 12,9 Zoll der 3. Generation, iPad Pro 11 Zoll der 1. Generation, iPad Air der 3. Generation, iPad der 8. Generation und iPad mini der 5. Generation.
- Nur die Zertifikatskorrektur, in iPadOS 17.7.12: iPad Pro 12,9 Zoll der 2. Generation, iPad Pro 10,5 Zoll und iPad der 6. Generation.

The Hacker News führt Korrekturen für den Zertifikatsfehler auch in Apples Systemen für Mac, Uhr, Fernseher und weitere Geräte auf.

## Was man tun kann

Das Update installieren, das für das Gerät angeboten wird: 27.3.1 oder die oben genannte Version, die zu einem älteren Modell gehört. BleepingComputer rät, das so bald wie möglich zu tun, auch wenn sich die bekannten Angriffe gegen wenige Personen richteten. In Apples Liste der Updates dieses Tages steht keine Version von iOS 26 für iPhones, nur eine für iPads.

## Was umstritten oder unbekannt ist

Apple nennt keine Einzelheiten zum Angriff oder zu seinen Zielen. Dass es sich um Söldner-Spyware gegen Angehörige der Zivilgesellschaft handelte, ist eine Schlussfolgerung von The Hacker News, keine Aussage von Apple. Apples Seiten zu den älteren Versionen sagen nicht, ob es die Backup-Lücke oder das Privat-Relay-Leck dort gibt.

Radocea vergleicht den Zertifikatsfehler mit „goto fail“, einem schweren Fehler bei Apple aus dem Jahr 2014, und schätzt, dass er seit 2018 in Geräten steckt. Apple nennt kein solches Datum und sagt nicht, dass dieser Fehler ausgenutzt wurde. Mysk sagte The Hacker News, dass Anfragen, mit denen Namen von Websites vorab aufgelöst werden, auch nach dem Update die DNS-Einstellungen des iPhones verraten.

## Quellen

- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21. Dezember 2026.
- The Hacker News, [Apple Patches iPhone Zero-Day Vulnerability Suspected of Exploitation in Targeted Attacks](https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html), 22. Dezember 2026.
- Apple, [About the security content of iPadOS 26.7.5](https://support.apple.com/en-us/150282), 21. Dezember 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21. Dezember 2026.
- Apple, [About the security content of iPadOS 17.7.12](https://support.apple.com/en-us/150284), 21. Dezember 2026.
- Apple, [Apple security releases](https://support.apple.com/en-us/100100), gelesen am 23. Dezember 2026.
- BleepingComputer, [Apple patches MobileBackup zero-day flaw exploited in attacks](https://www.bleepingcomputer.com/news/security/apple-patches-mobilebackup-zero-day-flaw-exploited-in-attacks/), 22. Dezember 2026.
- Supernetworks, [Apple TLS is bugged, yet again](https://www.supernetworks.org/pages/blog/never-a-boring-ssl), von Alex Radocea, 21. Dezember 2026.
- The Hacker News, [Apple iOS 27.3 Brings Back iCloud Private Relay Bug Exposing Real IP Addresses](https://thehackernews.com/2026/12/apple-ios-273-brings-back-icloud.html), 15. Dezember 2026.
- CISA, [CISA Adds Two Known Exploited Vulnerabilities to Catalog](https://www.cisa.gov/news-events/alerts/2026/12/22/cisa-adds-two-known-exploited-vulnerabilities-catalog), 22. Dezember 2026.
