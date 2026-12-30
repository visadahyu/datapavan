---
title: "Datapavans Labor: Die Banking-App Blu las beim Öffnen die Zwischenablage und kontaktierte zwei Marketingdienste"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  head: "Banking-App Blu las beim Öffnen die Zwischenablage"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "Auf dem eigenen Telefon des Projekts mit Android 11 las Version 3.11.0.40 von Blu, der App der Digitalbank der Bank Saman, beim Öffnen die Zwischenablage; Android 11 zeigt dabei keinen Hinweis. Während der Nutzung verband sie sich neben dem Server der Bank mit WebEngage, einem Dienst für Marketinganalysen, und mit AdTrace, einem Dienst, der Installationen ihrer Quelle zuordnet. Ihr veröffentlichter Build enthält außerdem Entwicklungs- und Testserver sowie eine Einstellung für Absturzberichte, die auf einen Entwicklungsserver zeigt, und ihr Code kann Gerätekennungen, Standort und Kontakte lesen und prüft auf Root, VPN, Emulatoren und Bedienungshilfen. Diese letzten Punkte wurden im Code gelesen, nicht im Betrieb beobachtet."
  why: "Alles, was vor dem Öffnen der App kopiert wurde, etwa ein Passwort oder ein Einmalcode, kann sie lesen, und Android 11 und älter weisen nicht darauf hin. Wer die Zwischenablage vor dem Öffnen leert und Standort und Kontakte verweigert, begrenzt, was sie bekommen kann; das Zurücksetzen der Werbe-ID begrenzt, was Werbe- und Marketingdienste über Apps hinweg verknüpfen können."
  disputed: "Die Bank wurde nicht gefragt, wie es Datapavans veröffentlichte Regel für das eigene Verhalten einer App vorsieht. Der Test umfasst eine Version auf einem Telefon am 12. November 2026; die aktuelle Version 3.12.0.43 wurde nicht getestet."
---

## Hintergrund

Blu ist die App der Blu Bank, einer Digitalbank der Bank Saman. Datapavan untersucht, wie sich Android-Apps auf einem Telefon verhalten, und seine Regeln für Befunde zu Apps anderer Hersteller (ADR 0064) sehen vor, dass das eigene Verhalten einer App, etwa was sie sammelt, wohin sie es sendet und was sie auf dem Telefon prüft, direkt veröffentlicht wird, wer auch immer der Hersteller ist. Dieser Befund ist von dieser Art, daher wurde die Bank vor der Veröffentlichung nicht gefragt.

## Was geschah

Am 12. November 2026 testete das Projekt Version 3.11.0.40 von Blu (Paket com.samanpr.blu), aus einer Datei installiert, auf seinem eigenen Telefon mit Android 11. Es sah zweimal hin: einmal beim Öffnen der App und einmal etwa zwei Minuten lang während der Nutzung. Die Netzwerkverbindungen wurden aus den Socket-Tabellen des Telefons selbst gelesen und beim ersten Hinsehen aus dem Netzwerkteil des Projekts; die Nutzung der Zwischenablage durch die App wurde aus dem Protokoll gelesen, das Android über den Zugriff jeder App auf geschützte Vorgänge führt. Die Installationsdatei der App wurde außerdem auf einem Computer gelesen, dort aber nie ausgeführt.

Was beobachtet wurde:

- **Die Zwischenablage.** Beim zweiten Hinsehen datierte das Protokoll von Android das letzte Lesen der Zwischenablage durch Blu auf den Moment, in dem die App geöffnet wurde; während der zwei Minuten Nutzung las sie sie nicht erneut. Android 11 zeigt keinen Hinweis, wenn eine App die Zwischenablage liest. Was Blu mit dem Gelesenen tut, wurde nicht beobachtet.
- **Zwei Marketingdienste.** Während der Nutzung verband sich Blu mit dem Server der Bank selbst sowie mit WebEngage, einem Dienst für Marketinganalysen, und AdTrace, einem Dienst zur Zuordnung von Installationen. Laut dem Protokoll von Blu selbst wurde in derselben Sekunde, in der Blu den Fokus verlor, eine neue Verbindung zu WebEngage geöffnet. Beim ersten Hinsehen verband sich die App in den zwei Minuten nach dem Öffnen nur mit WebEngage. Die Inhalte dieser Verbindungen sind verschlüsselt und wurden nicht gelesen.

Was im Code gelesen und nicht im Betrieb beobachtet wurde:

- der Release-Build nennt zwei Hosts unter der eigenen Domain der Bank, deren Namen sie als Entwicklungsserver und als Testserver ausweisen;
- er enthält eine Einstellung für Sentry, einen Dienst für Absturzberichte, die auf einen als Entwicklungsserver benannten Host zeigt; eine Verbindung dorthin wurde nicht beobachtet;
- der Code, der von Blu selbst oder der der mitgelieferten Bibliotheken, kann Gerätekennungen, die Werbe-ID, den Mobilfunkanbieter der SIM, den Standort, die Kontakte, die Zwischenablage und den Namen des WLANs lesen und prüft auf Root, ein VPN, einen Emulator, Werkzeuge zum Verändern von Apps und Bedienungshilfen. Das ist, was der Code kann, kein Beweis, dass er es tut.

Auf dem Testtelefon waren Kamera, Mikrofon, Standort, Kontakte und Speicher nicht freigegeben, daher hätte Android während des Tests jedes Lesen von Standort oder Kontakten verweigert.

## Wer betroffen ist

Der Befund betrifft Version 3.11.0.40 auf einem Telefon mit Android 11. Am 19. Dezember 2026 antwortete der Web-Store von Google Play für das Paket der App in den Stores der drei geprüften Länder mit „nicht gefunden“, und der Eintrag der App bei Cafe Bazaar, einem Android-Store, zeigte Version 3.12.0.43, aktualisiert am 14. Dezember 2026. Diese Version wurde nicht getestet.

## Was man tun kann

Die Befundseite des Projekts schlägt vor: Kopieren Sie vor dem Öffnen von Blu etwas Harmloses, damit nichts Sensibles in der Zwischenablage bleibt (manche Tastaturen können sie auch leeren), und achten Sie unter Android 12 und neuer auf die kurze Meldung, die Android zeigt, wenn eine App liest, was eine andere kopiert hat; lassen Sie Kamera, Standort und Kontakte verweigert, sofern keine Funktion, die Sie nutzen, sie braucht; setzen Sie die Werbe-ID des Telefons in den Android-Einstellungen zurück oder löschen Sie sie; und installieren Sie die App über den eigenen Kanal der Bank und halten Sie sie aktuell.

## Was umstritten oder unbekannt ist

Die Bank wurde nicht gefragt, wie es ADR 0064 für das eigene Verhalten einer App vorsieht; eine Antwort, falls sie eine gibt, wird auf der Befundseite zitiert. Nicht geprüft: der Datenverkehr der App nach der Anmeldung und was eine Verbindung übertrug; andere Versionen als 3.11.0.40; ob der Code, der Kennungen, Standort oder Kontakte liest, jemals aufgerufen wird; das Signaturzertifikat der App im Vergleich mit einem, das die Bank veröffentlicht. Die Befunde beruhen auf einem Telefon, einer Version und einem Tag.

## Quellen

- Datapavan, [Blu (bank app) 3.11.0.40: the clipboard, development hosts and marketing services](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md), 19. Dezember 2026.
- Cafe Bazaar, [Eintrag von Blu](https://cafebazaar.ir/app/com.samanpr.blu), gelesen am 21. Dezember 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19. Dezember 2026.
