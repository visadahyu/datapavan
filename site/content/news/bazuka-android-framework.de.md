---
title: "ThreatFabric beschreibt Bazuka, Android-Malware, die sich hinter einem Bild des Startbildschirms versteckt"
date: 2026-11-18
categories: ["malware"]
params:
  head: "Bazuka: Android-Malware hinter einem Bild des Homescreens"
  source: "ThreatFabric"
  link: "https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html"
  what: "ThreatFabric fand Bazuka Ende Oktober bei der Untersuchung einer App zur Weiterleitung von Kartendaten: einen Dropper, einen Kern und 23 Module, die Tastatureingaben mitschneiden, die PIN oder das Muster der Displaysperre abgreifen, SMS und Einmalcodes lesen, Krypto-Wallet-Adressen in der Zwischenablage austauschen und Daten kontaktloser Karten weiterleiten. Über die Bedienungshilfe schaltet sie die Schutzkomponente von Google Play ab und aktiviert „Debugging über WLAN“, um sich mehr Zugriff zu verschaffen. Was sie tut, kann sie hinter einem Screenshot des Start- oder Sperrbildschirms verbergen."
  why: "Das Opfer installiert zuerst eine App von einer Download-Seite, angelockt etwa mit Inhalten für Erwachsene; sobald die Malware die Bedienungshilfe erhalten hat, erteilt sie sich ihre Berechtigungen selbst."
  disputed: "ThreatFabric nennt keine angegriffenen Banken oder Länder und keine Zahl der Opfer. Einstellungen im Dropper-Baukasten sollen der App helfen, die Prüfung von Google Play zu bestehen, was ThreatFabric als Absicht der Urheber deutet, Google Play zu nutzen; ein Anzeichen dafür, dass dies geschehen ist, sah ThreatFabric aber nicht."
---

## Hintergrund

ThreatFabric, ein niederländisches Unternehmen für mobile Sicherheit, untersucht Banking-Trojaner: Schadsoftware, die von Telefonen Geld oder Kontozugänge stiehlt. Eine wachsende Art, NFC-Relay-Schadsoftware, liest die kontaktlose Bankkarte des Opfers über das Telefon aus und leitet ihre Daten an Kriminelle an einem anderen Ort weiter. ThreatFabric erklärt, dass solche Schadsoftware meist einfach aufgebaut ist: eine Lese-App, eine App, die die Karte emuliert, und ein Server dazwischen.

## Was geschah

Am 18. November 2026 veröffentlichte ThreatFabric seine Analyse von Bazuka, das es Ende Oktober 2026 bei der Untersuchung eines Vorfalls mit einer NFC-Relay-App gefunden hatte. Was es für eine einfache Hülle um ein Open-Source-Projekt gehalten hatte, erwies sich als vollständiges Schadsoftware-Framework: ein Dropper oder Downloader, ein Kern und 23 Module.

In der Probe, die ThreatFabric zurückverfolgen konnte, deutete der Dateiname des Droppers auf Inhalte für Erwachsene als Köder hin, ein Thema, das laut ThreatFabric inzwischen verbreitet ist. Der Dropper bittet das Opfer um die Berechtigung, Apps aus anderen Quellen zu installieren, und installiert dann die nächste Stufe, die den Kern und die Module lädt, die die Betreiber brauchen. Kriminelle, die Opfer anlocken, sogenannte Traffer, richten Landingpages mit einem Vorwand wie IPTV-Apps ein.

Der Kern meldet Angaben zum Gerät an den Server der Betreiber und wartet auf Befehle. Er verschafft sich Berechtigungen über die Bedienungshilfe und über ADB, den Debugging-Kanal von Android: Er kann die Einstellungen öffnen, „Entwickleroptionen“ und „Debugging über WLAN“ einschalten und den Kopplungscode abgreifen, um sich selbst mit dem Debugging-Dienst zu verbinden. Mit der Bedienungshilfe schaltet er die Schutzkomponente von Google Play ab. Er kann auf Befehl einen Screenshot des Startbildschirms oder des Sperrbildschirms über alles andere legen, eine Overlay-Technik, die ThreatFabric nach eigenen Angaben noch nicht gesehen hatte, und er kann sich gegen Deinstallation wehren und seine eigenen Daten löschen.

Zu den Modulen gehören ein Keylogger, der nach Kartennummern, Wallet-Adressen und Passwörtern sucht; das Abgreifen von PIN, Passwort oder Muster des Sperrbildschirms; das Lesen, Senden und Löschen von SMS und das Abfangen von Einmalcodes; das Ersetzen von BTC-, ETH-, TRC20- und SOL-Wallet-Adressen in der Zwischenablage; das Lesen von Kontakten; Standort; Fotos, Kameravideo und Mikrofonaudio; Fernsteuerung und Bildschirmübertragung; Rufumleitung und USSD-Anfragen; ein Proxy, der den Datenverkehr anderer über das Telefon leitet; und das Auslesen kontaktloser Bankkarten. Das Kontrollpanel der Betreiber, dessen Code ohne Anmeldung offenlag, enthält KI-Sprachmodelle, die den Betreibern helfen, Opfer zu bewerten und Infektionen zu verwalten.

## Wer betroffen ist

Der Bericht betrifft Android-Telefone. ThreatFabric sagt nicht, welche Banken oder Länder oder wie viele Menschen ins Visier genommen wurden. Es weist darauf hin, dass der Kern nach Bildschirmelementen auf Russisch, Englisch, Chinesisch und Japanisch sucht und dass es bereits erste Versuche sieht, das Framework in freier Wildbahn einzusetzen.

## Was man tun kann

Keine der beiden Quellen gibt Ratschläge für Nutzer. Der Bericht zeigt, dass die verfolgte Infektion mit einer App begann, die von einer Website außerhalb von Google Play heruntergeladen wurde und um die Berechtigung bat, andere Apps zu installieren; dass die Schadsoftware dann die Bedienungshilfe anstrebte; und dass sie „Entwickleroptionen“ und „Debugging über WLAN“ selbst einschaltet.

## Was umstritten oder unbekannt ist

ThreatFabric konnte die Stufe, die der Dropper installiert, nicht beschaffen. Es fand im Kontrollpanel Einstellungen zum Bauen eines Droppers mit minimalen Berechtigungen, damit die App die Prüfung von Google Play leichter besteht; es deutet dies als Absicht der Autoren, über Google Play zu verbreiten, sagt aber, es habe kein Anzeichen gesehen, dass das geschehen ist. Es nennt keine Opfer, Banken oder Länder und keine Zahl der Infektionen.

## Quellen

- ThreatFabric, [Bazuka: The Fraud Framework That Can Do It All](https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all), 18. November 2026.
- The Hacker News, [Bazuka Android Malware Uses Fake Screen Overlays to Hide Credential Theft and Device Control](https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html), 20. November 2026.
