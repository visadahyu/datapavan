---
title: "Claude schickte Chat-Titel und den Standort mancher Telefone an eine Firma für Betrugserkennung, sagt Anthropic"
date: 2027-01-01
categories: ["data"]
params:
  head: "Claude: Chat-Titel und Standorte mancher Telefone an Sift"
  source: "Anthropic"
  link: "https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html"
  what: "Anthropic, der Hersteller des KI-Assistenten Claude, sagt, es habe unbeabsichtigt die Titel von Chats, Projekten und Artefakten an Sift geschickt, eine Firma, mit deren Hilfe es gefälschte Konten und Betrug erkennt. In Fällen, die es begrenzt nennt, könnte Sift auch den Standort eines Telefons erfasst haben, wenn jemand der mobilen Claude-App Zugriff darauf gegeben hatte. Die Titel gingen aus der Web- und der Desktop-Version heraus, zu verschiedenen Zeiten zwischen Juni 2024 und Dezember 2026. Anthropic sagt, vollständige Gespräche seien nicht weitergegeben worden und Sift arbeite mit ihm an der Löschung der Daten. Tage zuvor hatte es eine versteckte Geräteprüfung in seiner Desktop-App beendet und erklärt, dass seine Telefon-Apps Code für eine ähnliche enthielten."
  why: "Ein Chat-Titel ist meist eine kurze Zusammenfassung des Chats und kann wörtlich wiederholen, was jemand eingegeben hat. Auf Telefonen kommt es auf den Standort an: Der Zugriff, den man einer App gibt, kann auch einer anderen Firma dienen, deren Code in ihr steckt. Laut Anthropic geht es um App-Versionen, die zwischen September 2025 und Juli 2026 erschienen sind; wer iOS oder Android nutzt, soll Version 1.260709 oder später haben."
  disputed: "Dass es unbeabsichtigt war, dass keine vollständigen Gespräche übermittelt wurden und dass die Daten gelöscht werden, ist allein Anthropics eigene Aussage. Wie viele Menschen betroffen sind und wie genau der Standort war, sagt es nicht. Bei der Geräteprüfung werfen Kritiker dem Unternehmen vor, herunterzuspielen, was sein Code konnte. Der Sicherheitsforscher Patrick Wardle, der die Mac-Version untersucht hat, würde die Prüfung nach dem, was er unter macOS nachprüfen konnte, nicht als Spyware „im herkömmlichen Sinn“ bezeichnen und hält Anthropics Erklärung für plausibel."
---

## Hintergrund

Anthropic sagt, es habe eine Zunahme gefälschter Konten beobachtet, die massenhaft angelegt und weiterverkauft werden, auch an Menschen, die es gesperrt hat. Um solche Konten zu erkennen, nutzt es Sift, eine externe Firma. Artefakte sind Dokumente und kleine Apps, die Claude in einem Chat erstellt.

## Was geschah

Am 27. Dezember schrieb ein Entwickler, der den Namen WildVariable01 verwendet, über ein verstecktes Modul in Claude Desktop, das den Computer untersuchte. Anthropic bestätigte die Prüfung und beendete sie. Andere suchten daraufhin weiter und fanden den Code von Sift in der Desktop- und der Web-Version. Später veröffentlichte Anthropic eine Seite darüber, was es an Sift geschickt hatte.

**Auf Telefonen:**

- Standort. Wenn jemand der Claude-App Zugriff darauf gegeben hatte, könnte Sift den Standort des Geräts erfasst haben.
- Geräteprüfung. Anthropic sagt, seine Apps für iOS und Android hätten Code enthalten, der „mit einem ähnlichen Test“ zu tun hatte. Er ist abgeschaltet, die erhobenen Daten werden gelöscht, und kommende Updates sollen den Code entfernen.

**Im Web und auf dem Desktop:**

- Titel von Chats, Projekten und Artefakten.
- Seitenadressen. Wer Claude über einen Link mit bereits eingetragener Frage öffnete, bei dem kann die Adresse diese Frage enthalten haben.
- Geräteprüfung. Sie lief laut Anthropic vom 15. bis 27. Dezember in der Desktop-App, bei weniger als 10 % der Konten der Tarife Free, Pro, Max und Ultra. Sie erfasste Angaben zu Hardware, System und Netzwerk, ob ein VPN oder Proxy in Gebrauch war, und Gerätekennungen. Diese wurden laut Anthropic auf dem Computer gehasht, also in einen unkenntlichen Code umgewandelt, bevor sie gesendet wurden; ausgenommen war ein Schlüssel, den die App selbst erzeugt hatte und der vor dem Speichern gehasht wurde. Anthropic sagt, der Test habe weder Chats noch Dokumente gelesen.

Der Forscher Lukasz Olejnik sagt, der Code von Sift in der Desktop-App und auf der Website sende die Konto-ID und fast 80 Angaben zum Gerät. Er werde von einer Adresse von Anthropic geladen, deshalb könne Blockern entgehen, dass die Daten an eine andere Firma gehen.

The Hacker News berichtet außerdem von einer zweiten Prüfung, die 23 Angaben zu Browser und Gerät erfassen sollte. Aus Claude Desktop wurde sie inzwischen entfernt.

## Wer betroffen ist

Beim Standort: Menschen, die der Claude-App unter iOS oder Android Zugriff darauf gegeben hatten, in Versionen, die zwischen September 2025 und Juli 2026 erschienen sind. Bei den Titeln: Nutzer von Claude im Web und in der Desktop-App, in allen Tarifen (Juni 2024 bis Dezember 2026); von Claude Code im Web (Januar bis Mai 2026) und in der Desktop-App (Januar bis Dezember 2026); und von Claude Duet im Web und in der Desktop-App (September bis Dezember 2026). Eine Telefon-App nennt Anthropics Liste hier nicht. Ausgenommen sind unter anderem die API und Claude Code im Terminal.

## Was man tun kann

- Auf dem Telefon Claude auf Version 1.260709 oder später aktualisieren und auch das kommende Update installieren, das den Code der Geräteprüfung entfernt.
- In den Einstellungen des Telefons nachsehen, ob Claude Zugriff auf den Standort hat, und ihn entziehen, wenn er nicht gebraucht wird. Laut Anthropic wird der Zugriff der mobilen App dort verwaltet.
- Im Web offene Tabs neu laden. Auf dem Computer Claude Desktop aktualisieren und neu starten.

Zur Geräteprüfung sagt Anthropic, niemand müsse etwas tun, damit die Daten gelöscht werden; es behalte nur, was das Gesetz verlange.

## Was umstritten oder unbekannt ist

Anthropic sagt nicht, was die Prüfung in den Telefon-Apps erfasst hat, wann und bei wie vielen Menschen. Die unabhängigen Analysen, die für diesen Beitrag gelesen wurden, betreffen die Desktop- und die Web-Version. Anthropic sagt, es untersuche weiter, was an Sift ging, und prüfe, was es mit anderen Firmen teilt. Es sagt auch, Sift habe ihm zugesichert, dass die Titel nicht zum Training der Modelle von Sift verwendet werden. Eine Stellungnahme von Sift enthält keine der Quellen.

Anthropic selbst sagt, der Code der Geräteprüfung sei „umfassender als für den Test nötig“ gewesen und hätte auf Daten zugreifen können, die es nicht erhoben habe. In einem Offline-Test der Windows-Version zählte WildVariable01 153 Systemabfragen. CyberInsider schreibt, dass sie auch lokale Benutzernamen und die Zahl der Tastatur- und Mausaktionen umfassten.

Der Kryptograf Nadim Kobeissi wirft Anthropic vor, seine Verantwortung kleinzureden, und der KI-Forscher Delip Rao sagt, es sei „ein Unternehmen der Massenüberwachung“ geworden. Anthropic sagt, es habe massenhaft angelegte gefälschte Konten stoppen wollen und werde nach Wegen suchen, bei solchen Tests offener zu sein.

Datapavan wird mit Hilfe von Claude entwickelt, und auch diese Meldung wurde damit entworfen.

## Quellen

- Anthropic, [Chat titles and location data erroneously shared with our fraud prevention provider](https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider), zuletzt geändert am 1. Januar 2027.
- The Hacker News, [Anthropic Removes Hidden Claude Desktop Fingerprinting Module, Disables Similar Android and iOS Code](https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html), 29. Dezember 2026, seither aktualisiert.
- Anthropic, [Removing a fraud prevention test from Claude](https://support.claude.com/en/articles/19289096-removing-a-fraud-prevention-test-from-claude), zuletzt geändert am 29. Dezember 2026.
- CyberInsider, [Anthropic rolls back Claude fingerprinting, pledges to delete user data](https://cyberinsider.com/anthropic-removes-claude-desktop-device-fingerprinting/), 29. Dezember 2026.
- Anthropic, [Does Claude use my location?](https://privacy.claude.com/en/articles/11186740-does-claude-use-my-location), gelesen am 1. Januar 2027.
