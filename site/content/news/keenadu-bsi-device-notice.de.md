---
title: "Das BSI warnt Besitzer von mit Keenadu infizierten Android-Geräten mit einem Pop-up, das über die Schadsoftware selbst kommt"
date: 2026-12-16
categories: ["malware"]
params:
  head: "Keenadu: BSI warnt Besitzer infizierter Android-Geräte"
  source: "BSI"
  link: "https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html"
  source2: "BfDI"
  link2: "https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html"
  what: "Das Bundesamt für Sicherheit in der Informationstechnik (BSI) teilte am 16. Dezember mit, dass es erstmals Menschen direkt auf ihren infizierten Geräten warnt. Es geht um Keenadu, eine Android-Schadsoftware, die vorinstalliert ausgeliefert wird, überwiegend auf preisgünstigen Tablets weniger bekannter Hersteller, und weitere Schadsoftware für Werbebetrug, das Abgreifen von Suchanfragen und den Vollzugriff auf das Gerät nachladen kann. Im Mai verpflichtete das BSI deutsche Internetanbieter, den Datenverkehr der Schadsoftware auf eigene Server des BSI umzuleiten, womit die Angreifer abgeschnitten wurden. Über diesen Kanal schickte das BSI der Schadsoftware Befehle, einen Hinweis anzuzeigen, der nach seinen Angaben auf keine Daten des Geräts zugreift, und es veröffentlichte den Quellcode des Hinweises. Die Maßnahme wurde mit dem BfDI, dem Bundesbeauftragten für den Datenschutz und die Informationsfreiheit, abgestimmt."
  why: "Laut BSI bedeutet sein Pop-up, dass das Gerät infiziert ist; ein echtes Pop-up verlangt nach Angaben des BSI keinen Klick auf einen Link, kein Passwort und keine Bankdaten und lässt sich auf der eigenen Website des BSI überprüfen. Es bereinigt das Gerät nicht: Keenadu steckt in der Firmware, daher reichen ein Virenscan oder das Zurücksetzen auf die Werkseinstellungen nicht aus, und nur ein sauberes Firmware-Update des Herstellers entfernt die Schadsoftware. Bis dahin rät das BSI, das Gerät nicht zu nutzen und die darauf verwendeten Passwörter von einem anderen Gerät aus zu ändern."
  disputed: "Es wurde kein Widerspruch gefunden. Das BSI nennt keine Zahl infizierter Geräte und weder Hersteller noch Modelle. Nach eigenen Angaben liest es keine Daten auf den Geräten, speichert aber Datensätze ihrer Verbindungen mit ihren IP-Adressen bis zu drei Monate."
---

## Hintergrund

Keenadu ist eine Backdoor, die Kaspersky im Februar 2026 beschrieben hat. Sie wird bei der Erstellung der Firmware in die Firmware einiger Android-Tablets eingebaut, ist also schon vor dem Verkauf des Geräts vorhanden, und ermöglicht ihren Betreibern, das Gerät aus der Ferne zu steuern. Das Bundesamt für Sicherheit in der Informationstechnik (BSI) beschreibt sie als Android-Schadsoftware, die überwiegend auf preisgünstigen Tablets weniger bekannter Hersteller vorinstalliert ausgeliefert wird und weitere Schadsoftware für Online-Werbebetrug, das Abgreifen von Suchanfragen und den Vollzugriff auf das Gerät nachladen kann.

## Was geschah

Am 16. Dezember 2026 gab das BSI bekannt, dass es erstmals Menschen direkt auf ihren infizierten Geräten über eine Infektion mit Schadsoftware informiert. Das BSI leitet den Datenverkehr zwischen infizierten Geräten und den Steuerservern der Angreifer auf eigene Server um, ein Verfahren namens Sinkholing. Nach seinen Angaben haben die Angreifer dadurch bereits den Zugriff auf die Schadsoftware verloren, und auf diesem Weg kann keine weitere Schadsoftware nachgeladen werden. Das BSI erkennt die Verbindungsversuche und gibt sie an die zuständigen Internetanbieter weiter, damit diese ihre Kunden benachrichtigen können.

Zusätzlich erscheint ab dem 16. Dezember 2026 auf den betroffenen Geräten ein Hinweis. Laut BSI ist mit seiner Anzeige kein Zugriff auf die Daten auf dem Gerät verbunden. Die dpa beschreibt den Hinweis, wie von teltarif veröffentlicht, als rote Warnmeldung, die auf Deutsch und Englisch angezeigt wird. Die Maßnahme erfolgte im Einvernehmen mit dem Bundesbeauftragten für den Datenschutz und die Informationsfreiheit (BfDI) und mit Unterstützung der Deutschen Telekom Security.

## Wer betroffen ist

Besitzer von mit Keenadu infizierten Android-Geräten, deren Datenverkehr über deutsche Internetanbieter die Server des BSI erreicht, überwiegend Menschen mit preisgünstigen Tablets weniger bekannter Hersteller. Kaspersky fand Keenadu in der Firmware von Tablets mehrerer Marken, darunter das iPlay 50 mini Pro von Alldocube, und zählte weltweit 13.715 Nutzer, die auf Keenadu oder seine Module gestoßen waren, die meisten in Russland, Japan, Deutschland, Brasilien und den Niederlanden.

## Was man tun kann

Laut BSI lassen sich betroffene Geräte nur durch die Installation eines sauberen Firmware-Updates bereinigen, und bis dahin sollten Menschen das Gerät nicht mehr nutzen. Es bittet alle, die den Hinweis sehen, sich auf der eigenen Website des BSI über die nächsten Schritte zu informieren. Die dpa berichtet, das BSI betone, dass ein Virenscan oder das Zurücksetzen auf die Werkseinstellungen nicht ausreicht, weil Keenadu in der Firmware steckt. Zu seiner Liste von Vorsichtsmaßnahmen gehören außerdem, das Tablet vom Internet zu trennen, darauf keine Passwörter oder Bankdaten einzugeben, beim Hersteller nachzufragen, ob eine neue Firmware verfügbar ist, und von einem anderen vertrauenswürdigen Gerät aus die Passwörter der auf dem Tablet genutzten Konten zu ändern, insbesondere des Google-Kontos, des E-Mail-Kontos und der Bankkonten.

Kaspersky empfiehlt ebenfalls, nach einem Firmware-Update des Herstellers zu suchen und das Gerät nicht zu benutzen, bis die Firmware ersetzt ist. Es warnt, dass eine selbst installierte Firmware das Gerät unbrauchbar machen kann.

## Was umstritten oder unbekannt ist

Es wurde kein Widerspruch gefunden. Die Mitteilung des BSI nennt keine Zahl infizierter Geräte in Deutschland und weder Hersteller noch Modelle. Kaspersky geht davon aus, dass Keenadu über einen Angriff auf die Lieferkette in die Firmware gelangt ist, die Hersteller also möglicherweise nicht wussten, dass ihre Geräte infiziert waren.

## Quellen

- BSI, [BSI informiert Betroffene über Schadsoftware-Infektionen](https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html) (auf Deutsch), 16. Dezember 2026.
- BfDI, [Kurzmeldung zur Keenadu-Maßnahme des BSI](https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html) (auf Deutsch).
- BSI, [Keenadu](https://www.bsi.bund.de/DE/Themen/Verbraucherinnen-und-Verbraucher/Cyber-Sicherheitslage/Methoden-der-Cyber-Kriminalitaet/Botnetze/Steckbriefe-aktueller-Botnetze/Steckbriefe/Keenadu/keenadu_node.html), die Seite des BSI zum Botnetz Keenadu und zu seinem Hinweis (auf Deutsch), gelesen am 21. Dezember 2026.
- dpa, über teltarif, [Tablet already infected at purchase: BSI warns with red popup](https://www.teltarif.de/en/bsi-keenadu-tablets-schadsoftware-android/news/108621.html) (automatische englische Übersetzung), 16. Dezember 2026.
- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17. Februar 2026.
