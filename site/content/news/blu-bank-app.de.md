---
title: "Datapavans Labor: Die Banking-App Blu las beim Öffnen die Zwischenablage und kontaktierte zwei Marketingdienste"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "Auf dem eigenen Telefon des Projekts mit Android 11 las Version 3.11.0.40 von Blu, der App der Digitalbank der Bank Saman, beim Öffnen die Zwischenablage; Android 11 zeigt dabei keinen Hinweis. Während der Nutzung verband sie sich neben dem Server der Bank mit WebEngage, einem Dienst für Marketinganalysen, und mit AdTrace, einem Dienst, der Installationen ihrer Quelle zuordnet. Ihr veröffentlichter Build enthält außerdem Entwicklungs- und Testserver sowie eine Einstellung für Absturzberichte, die auf einen Entwicklungsserver zeigt, und ihr Code kann Gerätekennungen, Standort und Kontakte lesen und prüft auf Root, VPN, Emulatoren und Bedienungshilfen. Diese letzten Punkte wurden im Code gelesen, nicht im Betrieb beobachtet."
  why: "Alles, was vor dem Öffnen der App kopiert wurde, etwa ein Passwort oder ein Einmalcode, kann sie lesen, und Android 11 und älter weisen nicht darauf hin. Wer die Zwischenablage vor dem Öffnen leert und Standort und Kontakte verweigert, begrenzt, was sie bekommen kann; das Zurücksetzen der Werbe-ID begrenzt, was Werbe- und Marketingdienste über Apps hinweg verknüpfen können."
  disputed: "Die Bank wurde nicht gefragt, wie es Datapavans veröffentlichte Regel für das eigene Verhalten einer App vorsieht. Der Test umfasst eine Version auf einem Telefon am 12. November 2026; die aktuelle Version 3.12.0.43 wurde nicht getestet."
---
