---
title: "Google stört IPIDEA, ein Proxy-Netzwerk, das auf gewöhnlichen Apps aufbaut"
date: 2026-01-29
categories: ["malware", "data"]
params:
  head: "IPIDEA: Google stört Proxy-Netzwerk in gewöhnlichen Apps"
  source: "Google Threat Intelligence Group"
  link: "https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network"
  source2: "iTnews"
  link2: "https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262"
  what: "Google ging rechtlich gegen IPIDEA vor und identifizierte über 600 Android-Apps, deren Code sich mit IPIDEA verband, oft über SDKs, für die Entwickler pro Download bezahlt wurden. Über die Telefone ihrer Nutzer konnte fremder Datenverkehr laufen. Laut Google warnt Play Protect auf zertifizierten Geräten nun vor Apps, die diese bekanntermaßen nutzen, und entfernt sie."
  why: "Eine App, die Sie für etwas anderes gewählt haben, kann Ihre Verbindung an andere verleihen, und dieser Datenverkehr ist mit Ihrer Adresse verknüpft."
  disputed: "IPIDEA bestreitet, je ein Botnetz betrieben oder kontrolliert zu haben, und sagt, Google habe es vorher nicht kontaktiert. Es räumt ein, dass offene Netzwerke missbraucht werden können und dass manche Wiederverkäufer seine Kundenprüfungen nicht vollständig anwenden."
---

## Hintergrund

Ein Residential-Proxy-Netz verkauft die Nutzung gewöhnlicher Heim-Internetanschlüsse: Der Datenverkehr eines Kunden geht über das Telefon, den Computer oder die TV-Box von jemandem hinaus und scheint von der Adresse dieses Haushalts zu kommen. Die Google Threat Intelligence Group (GTIG) erklärt, dass solche Netze Code brauchen, der auf Millionen von Verbrauchergeräten läuft. Er gelangt vorinstalliert auf Geräte, über Apps mit verstecktem Proxy-Code oder über Apps, die Menschen für ihre „überschüssige Bandbreite“ bezahlen.

## Was geschah

Am 29. Januar 2026 erklärte die GTIG, Google und Partner seien in jener Woche gegen IPIDEA vorgegangen, das sie für eines der größten Residential-Proxy-Netze der Welt hält. Google ging rechtlich gegen Domains vor, die zur Steuerung von Geräten und zum Durchleiten von Verkehr über sie dienten, sowie gegen Domains zur Vermarktung der Produkte von IPIDEA; teilte technische Details zu den Software-Kits von IPIDEA mit Plattformen, Strafverfolgung und Forschern; und ließ Google Play Protect Nutzer vor Apps warnen, von denen bekannt ist, dass sie diese Kits enthalten, sie entfernen und neue Installationen blockieren. Die GTIG geht davon aus, dass dies den Bestand an Geräten, der den Betreibern zur Verfügung stand, um Millionen verringert hat.

Laut GTIG kontrollieren dieselben Personen eine Reihe unabhängig wirkender Proxy- und VPN-Marken sowie mehrere Software Development Kits (SDKs), die Entwickler gegen Geld in ihre Apps einbauen können, meist pro Download bezahlt: Castar SDK, Earn SDK, Hex SDK und Packet SDK. Enthält eine App ein solches Kit, wird das Gerät zum Exit-Knoten des Netzes, während die App ihre normale Aufgabe weiter erfüllt. Die GTIG fand mehr als 600 Android-Apps aus mehreren Downloadquellen mit Code, der sich mit den Steuerservern des Netzes verbindet; die meisten waren gewöhnliche Werkzeuge, Spiele und Inhalts-Apps. Einige kostenlose VPN-Apps derselben Betreiber, etwa Galleon VPN und Radish VPN, schlossen Geräte ebenfalls ohne klare Offenlegung an das Netz an. Die GTIG fand außerdem 3.075 Windows-Dateien, die das Netz kontaktierten.

Die GTIG erklärt, die Kits von IPIDEA hätten dazu beigetragen, Geräte zu Botnetzen wie BadBox 2.0, Aisuru und Kimwolf hinzuzufügen, und sie habe in einer Woche im Januar 2026 gesehen, wie mehr als 550 Bedrohungsgruppen Exit-Knoten von IPIDEA nutzten, um ihre Aktivitäten zu verschleiern.

## Wer betroffen ist

Menschen mit Apps, die diese Kits enthalten, auf Android und anderen Systemen, sowie Besitzer nicht zertifizierter Geräte wie TV-Boxen mit versteckter Proxy-Software. Laut GTIG leihen solche Nutzer ihre Adresse für die Aktivitäten anderer, was dazu führen kann, dass sie markiert oder gesperrt werden, und Verkehr, den sie nicht kontrollieren, läuft über ihr Gerät; ihre Analyse ergab, dass der Proxy von IPIDEA auch Verkehr an die Geräte selbst schickte, was andere Geräte im selben Heimnetz gefährden kann.

## Was man tun kann

Die GTIG rät, bei Apps, die für „ungenutzte Bandbreite“ oder das „Teilen Ihres Internets“ bezahlen, äußerst vorsichtig zu sein; offizielle App-Stores zu nutzen; die Berechtigungen von VPN- und Proxy-Apps Dritter zu überprüfen; Google Play Protect eingeschaltet zu lassen; und vernetzte Geräte wie TV-Boxen bei seriösen Herstellern zu kaufen und dabei zu prüfen, ob ein Gerät von Play Protect zertifiziert ist.

## Was umstritten oder unbekannt ist

IPIDEA, das laut iTnews zu Jiangsu Aidi Information Technology gehört, antwortete mit einer Erklärung auf seiner Website. Es erklärte, es habe nie ein Botnetz betrieben oder kontrolliert und werde das nicht tun, bestritt, Betreiber oder Technikanbieter von BadBox 2.0 zu sein, und sagte, die GTIG habe es vor der Veröffentlichung nicht kontaktiert. Apps, die sein SDK nutzen, müssten Nutzern beim ersten Start mitteilen, dass ihr Gerät als Exit-Knoten dienen kann, und es prüfe die Identität seiner Kunden, räumte aber ein, dass manche Wiederverkäufer diese Prüfungen nicht streng anwenden. Es räumte ein, dass jedes offene Netz missbraucht werden kann. Die GTIG weist darauf hin, dass Überschneidungen zwischen Proxy-Netzen genaues Zählen und Zuordnen erschweren. iTnews berichtete am 4. Februar 2026, dass die Unternehmenswebsite von IPIDEA nicht mehr erreichbar war.

## Quellen

- Google Threat Intelligence Group, [No Place Like Home Network: Disrupting the World's Largest Residential Proxy Network](https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network), 29. Januar 2026.
- iTnews, [Global proxy operator IPIDEA denies Google's malicious intent allegations](https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262), 30. Januar 2026, aktualisiert am 4. Februar 2026.
