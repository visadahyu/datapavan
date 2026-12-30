---
title: "Europäisches Parlament debattiert über Spyware, die über gezielte Werbung verbreitet wird, nach dem AdFection-Bericht von Citizen Lab"
date: 2026-12-17
categories: ["spyware", "data"]
params:
  head: "Spyware über gezielte Werbung: Debatte im EU-Parlament"
  source: "European Parliament"
  link: "https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today"
  source2: "Citizen Lab"
  link2: "https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/"
  what: "Citizen Lab berichtete im Oktober, dass Discover-Tech, eine israelische Werbefirma, eine Plattform betrieb, mit der Spyware-Hersteller eine Person über ihre Werbe-ID oder IP-Adresse auswählen und das Gerät in dem Moment infizieren konnten, in dem eine Anzeige erschien, ohne Antippen. Es brachte Angriffe in den Jahren 2024 und 2025 auf mindestens 45 Geräte bei Al Jazeera mit auf diese Weise ausgelieferter Spyware von Candiru in Verbindung. Von März bis Juni 2026 wurden Anzeigen der Firma mit ihrem Angriffsskript in 75.373 Android- und iOS-Apps und auf 120.768 Websites gezeigt. Am 17. Dezember debattierte das Europäische Parlament über jüngste Enthüllungen zu digitaler Werbung, die zur Auslieferung von Zero-Click-Spyware genutzt wird."
  why: "Die meisten Menschen, denen diese Anzeigen gezeigt wurden, waren nicht ausgewählt und erhielten keinen Angriffscode, doch die Anzeigen schickten trotzdem Daten über ihr Gerät an die Firma. Citizen Lab rät, die Werbe-ID des Telefons zurückzusetzen, das Werbetracking abzuschalten und Werbung zu blockieren."
  disputed: "Discover-Tech und Candiru antworteten Citizen Lab nicht. Die Anzeigen erreichten auch Netzwerke der NATO, der Vereinten Nationen und von EU-Institutionen, doch laut Citizen Lab bestätigt eine dort gezeigte Anzeige für sich genommen weder eine gezielte Auswahl noch eine Infektion."
---

## Hintergrund

Wenn eine App oder eine Website eine Anzeige zeigt, wird die Anzeige meist in einer Echtzeit-Auktion ausgewählt. Der Werbecode der App gibt Angaben über Nutzer und Gerät weiter, etwa Werbe-IDs, Standort und IP-Adresse, damit Käufer entscheiden können, ob sie bieten. Citizen Lab erklärt, dass dieses System so gebaut ist, dass Käufer eine einzelne Person über ihre mobile Werbe-ID, eine Cookie-ID oder eine IP-Adresse gezielt ansprechen können, und dass eine Anzeige Code mitbringen kann, der während ihrer Anzeige in der App oder im Browser läuft.

## Was geschah

Am 15. Oktober 2026 veröffentlichte Citizen Lab an der Universität Toronto einen Bericht über Discover-Tech, ein Unternehmen mit Sitz in Israel, das sich als Werbefirma darstellt. Citizen Lab stellte fest, dass das Unternehmen eine Plattform namens Controlium betreibt, mit der seine Kunden eine Person über Werbe-ID, Browser-Kennung oder IP-Adresse auswählen und dann beim Anzeigen einer Anzeige ein Profil des Geräts erstellen oder es automatisch infizieren können. Citizen Lab nennt diese Art von Angriff AdFection. Es bezeichnet den Bericht als erste öffentliche technische Bestätigung eines Zero-Click-Spyware-Angriffs, der über gezielte Anzeigen ausgeliefert wurde.

Viele Anzeigen des Unternehmens enthielten ein Skript, das beim Anzeigen einen Server von Discover-Tech kontaktierte und die Werbe-IDs des Nutzers übermittelte. Der Server entschied, ob dieses Gerät Code erhalten sollte. Für die meisten Betrachter gab er nichts zurück.

In den Jahren 2024 und 2025 wurden mindestens 45 Geräte beim Nachrichtensender Al Jazeera bei Angriffen ins Visier genommen, die Citizen Lab mit hoher Sicherheit mit der Spyware von Candiru in Verbindung bringt, ausgeliefert über Anzeigen von Discover-Tech. Netzwerkprotokolle von Al Jazeera zeigten, dass jedes infizierte Gerät zuerst die Server von Discover-Tech kontaktierte, dann einen Prüfserver von Candiru und dann einen Befehlsserver von Candiru. Die von einem Gerät gesicherte Spyware-Probe war eine Windows-Datei. Candiru hat sich inzwischen in Integrity Labs umbenannt.

Citizen Lab analysierte außerdem fast vier Milliarden Gebotsdatensätze, die ein Server von Discover-Tech für jeden offen gelassen hatte. Von März bis Juni 2026 wurden Anzeigen mit dem Angriffsskript Nutzern von 75.373 Android- und iOS-Apps und Besuchern von 120.768 Websites gezeigt. Citizen Lab stellte fest, dass Discover-Tech bei Google und beim Branchenverband IAB Europe als zugelassener Anbieter geführt worden war und dass beide es Anfang Oktober 2026 entfernten; Google sperrte zudem seinen Zugang zu seinen Werbebörsen.

Am 17. Dezember 2026 hielt das Europäische Parlament mit dem Exekutiv-Vizepräsidenten der Kommission Stéphane Séjourné eine Plenardebatte über „jüngste Enthüllungen über die Nutzung digitaler Werbung als Waffe für Zero-Click-Spyware“. EU Perspectives berichtete, er habe gesagt, die Informationen seien, falls sie zuträfen, äußerst besorgniserregend, ihre Untersuchung sei aber Sache der nationalen Behörden.

## Wer betroffen ist

Die Anzeigen liefen in Android- und iOS-Apps vieler Art, darunter Mediaplayer, ein Messenger, Spiele, Wetter- und E-Mail-Apps, sowie auf Nachrichten- und anderen Websites in vielen Ländern. Laut Citizen Lab zeigten iOS-Apps weniger dieser Anzeigen als Android-Apps. Seine Daten zeigen Anzeigen, die in den Netzen der NATO, der Vereinten Nationen, des Europäischen Parlaments, der Europäischen Kommission und des Generalsekretariats des Rates der EU sowie von Ministerien, Streitkräften und Infrastrukturbetreibern in mehreren Ländern angezeigt wurden.

## Was man tun kann

Citizen Lab nennt Schritte, die einen Teil dieses Risikos verringern: die Werbe-ID des Telefons regelmäßig zurücksetzen, Anzeigen-Tracking abschalten und die Widerspruchsmöglichkeiten der Apps nutzen; im Browser eine vertrauenswürdige Erweiterung zum Blockieren von Werbung verwenden und einen Browser in Betracht ziehen, der Tracking blockiert; und Werbeblockierung für das ganze Netzwerk in Betracht ziehen, etwa auf einem Router zu Hause. Wer wegen seiner Person oder seiner Tätigkeit einem höheren Risiko ausgesetzt ist, dem empfiehlt es fachkundige Hilfe.

## Was umstritten oder unbekannt ist

Discover-Tech, Candiru (Integrity Labs) und mehrere weitere im Bericht genannte Unternehmen beantworteten die Anfragen von Citizen Lab nicht innerhalb der gesetzten Frist. Citizen Lab erklärt, dass eine in einem sensiblen Netz angezeigte Anzeige für sich genommen weder ein gezieltes Ansprechen noch eine Infektion bestätigt und dass sein Einblick nur eine der Werbeplattformen des Unternehmens über einen begrenzten Zeitraum umfasst. Wie viele Menschen tatsächlich infiziert wurden, ist nicht bekannt.

## Quellen

- European Parliament, [EP Today](https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today), 17. Dezember 2026.
- Citizen Lab, [Exposing AdFection: How Discover-Tech Turned Targeted Ads Into a Pipeline for Zero-Click Mercenary Spyware](https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/) (Bericht 195), 15. Oktober 2026.
- EU Perspectives, [Spyware adverts put Israel's EU data privileges under fire](https://euperspectives.eu/2026/12/european-lawmakers-demand-action-as-online-ads-becomes-a-weapon-for-spyware/), 18. Dezember 2026.
