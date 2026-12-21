---
title: "Hackerangriff auf Gravy Analytics zeigt, wie Standortdaten aus Apps zu Datenhändlern gelangen"
date: 2025-01-07
categories: ["data"]
params:
  source: "404 Media"
  link: "https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/"
  source2: "The Register"
  link2: "https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/"
  what: "Hacker gaben an, Kundenlisten und Smartphone-Standortdaten beim Datenhändler Gravy Analytics gestohlen zu haben, der später einen Einbruch bestätigte. Laut einer Klage kamen die Koordinaten über Apps, darunter Tinder, Grindr und Candy Crush."
  why: "Standortdaten aus alltäglichen Apps können bei Unternehmen landen, von denen der Nutzer nie gehört hat, und dann bei Hackern."
  disputed: "Gravy sagt, es verfolge Nutzer nicht selbst und lizenziere die Daten von Datenhändlern und Aggregatoren. Die Größe von 17 TB ist eine Behauptung des Hackers, und die App-Liste stammt aus einer Klage."
---

## Hintergrund

Gravy Analytics ist ein US-Händler für Standortdaten; seine Tochter Venntel hat Standortdaten von Smartphones an die US-Regierung verkauft, berichtet 404 Media. 2023 fusionierte es mit Unacast, einem in Norwegen gegründeten Unternehmen. TechCrunch berichtet, dass Gravy nach eigenen Angaben täglich mehr als eine Milliarde Geräte verfolgt und einen großen Teil seiner Daten aus Real-Time Bidding bezieht, den Auktionen im Bruchteil einer Sekunde, die entscheiden, welche Anzeige ein Telefon zeigt, und bei denen Bieter Angaben zum Gerät, seine IP-Adresse und manchmal seinen genauen Standort sehen können.

## Was geschah

Am 7. Januar 2025 berichtete 404 Media, dass Hacker behaupteten, in Gravy Analytics eingedrungen zu sein und Kundenlisten, Informationen über die gesamte Branche und Standortdaten von Smartphones gestohlen zu haben, die genaue Bewegungen von Menschen zeigen, und dass sie mit der Veröffentlichung drohten. The Register berichtet, dass ein Krimineller auf XSS, einem russischsprachigen Cybercrime-Forum, Screenshots veröffentlichte und behauptete, 17 TB an Datensätzen seien aus dem Amazon-Cloud-Speicher des Unternehmens entwendet worden.

In einer von seinen Anwälten eingereichten Meldung an die norwegische Datenschutzbehörde erklärte Gravy Analytics, es habe am 4. Januar 2025 einen unbefugten Zugriff auf seine Amazon-Cloud-Umgebung festgestellt, offenbar über einen missbräuchlich erlangten Zugriffsschlüssel, und davon durch den Eindringling selbst erfahren. Es erklärte, der Eindringling habe einige Dateien erlangt, deren Inhalt und ob sie personenbezogene Daten enthielten noch untersucht würden; etwaige personenbezogene Daten stünden wahrscheinlich in Verbindung mit Nutzern von Diensten Dritter, die Gravy Daten liefern; und es habe seine Zugriffsschlüssel geändert und seine Datenverarbeitungsplattform kurzzeitig vom Netz genommen. Es informierte außerdem das britische Information Commissioner's Office.

TechCrunch berichtete, dass der Hacker eine Probe von mehr als 30 Millionen Standortpunkten veröffentlichte, laut Baptiste Robert von Predicta Lab, der sie erhielt. Sie enthielt Geräte im Weißen Haus, im Kreml, in der Vatikanstadt und auf Militärstützpunkten und konnte eine gewöhnliche Person von New York bis zu ihrem Zuhause in Tennessee verfolgen. The Register berichtete am 6. Februar 2025, dass eine neue Klage in Nordkalifornien, mindestens die vierte gegen Gravy seit Januar, behauptet, die gestohlenen Daten enthielten zig Millionen Telefonkoordinaten in den USA, Russland und Europa, erlangt über Apps wie Tinder, Grindr, Candy Crush, Subway Surfers, Moovit, MyFitnessPal und viele VPN-Apps.

## Wer betroffen ist

Menschen, deren Telefon-Apps im Werbesystem Anzeigen zeigten oder den Standort teilten, auf Android und iPhone, in vielen Ländern. TechCrunch merkt an, dass in der Probe genannte Apps, darunter FlightRadar, Grindr und Tinder, jede direkte Geschäftsbeziehung zu Gravy bestritten, aber einräumten, Anzeigen zu zeigen; aufgrund der Funktionsweise des Werbesystems können Daten der Nutzer einer App ohne Wissen oder Zustimmung der App erfasst werden.

## Was man tun kann

TechCrunch schlägt unter Berufung auf die Electronic Frontier Foundation einen Werbe- oder Inhaltsblocker auf dem Telefon vor. Unter Android rät es, in den Einstellungen des Telefons zu Datenschutz und dann Werbung zu gehen und die Werbe-ID zu löschen, wenn es die Option gibt, oder sie sonst regelmäßig zurückzusetzen; auf einem iPhone, die Tracking-Anfragen von Apps abzuschalten. Es ergänzt, dass es die vorhandene Datenmenge verringert, Apps den genauen Standort zu verweigern, wenn sie ihn nicht brauchen.

## Was umstritten oder unbekannt ist

Gravy erklärt, es verfolge keine Telefonnutzer und erfasse Standortdaten nicht direkt von Menschen oder Apps, sondern lizenziere kommerziell verfügbare Daten, die Händler und Aggregatoren in großem Umfang kaufen. Die Größe von 17 TB ist eine Behauptung des Hackers; die eigene Meldung des Unternehmens bestätigte den Inhalt der Dateien nicht. Die Liste der Apps stammt aus den Vorwürfen einer Klage, nicht aus einer gerichtlichen Feststellung. 404 Media stellte fest, dass ein großer Teil der Standortdaten aus IP-Adressen abgeleitet war, statt vom GPS eines Telefons zu stammen. Gravy-Unacast antwortete The Register nicht.

## Quellen

- 404 Media, [Hackers Claim Massive Breach of Location Data Giant, Threaten to Leak Data](https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/), 7. Januar 2025 (nur der Anfang ist frei lesbar).
- The Register, [Coordinates of millions of smartphones feared stolen, sparking yet another lawsuit against data broker](https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/), 6. Februar 2025.
- Gravy Analytics / Unacast, [Notification of a personal data breach to the Norwegian Data Protection Authority](https://s3.documentcloud.org/documents/25485205/datatilsynet-unacast-security-incident-notification-redacted.pdf) (geschwärzte Kopie bei DocumentCloud), Januar 2025.
- TechCrunch, [A breach of Gravy Analytics' huge trove of location data threatens the privacy of millions](https://techcrunch.com/2025/01/13/gravy-analytics-data-broker-breach-trove-of-location-data-threatens-privacy-millions/), 13. Januar 2025.
