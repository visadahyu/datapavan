---
title: "Telegram isoliert die Nachrichten-Widgets von Bots unter Android nach einer gemeldeten Lücke, die sein Chef bestreitet"
date: 2026-11-12
categories: ["flaws"]
params:
  head: "Telegram isoliert Bot-Widgets nach gemeldeter Lücke"
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Mit Telegrams neuen Widgets können Bots kleine Programme senden, die in einem Chat auf dem Gerät des Nutzers laufen. Zwei Tage nachdem Bots sie senden konnten, veröffentlichte ein Konto namens V12 ein Video mit der Behauptung, nun könne jede Nachricht Code ausführen. Telegrams veröffentlichter Quellcode für Android 13.2.2 verlegte die Widget-Engine daraufhin in einen eigenen, isolierten Prozess mit einem Filter für Systemaufrufe. Die Sicherheitsfirma NebuSec sagt, sie habe auf zwei Wegen Code an diesem Filter vorbeigebracht, vorgeführt auf einem Testserver."
  why: "Der Widget-Code eines Bots läuft auf dem Telefon selbst, seine Sicherheit hängt also an Telegrams Sandbox; derzeit dürfen im Live-Dienst nur zugelassene Bots Widgets senden."
  disputed: "Pavel Durov, Telegrams Chef, schrieb, das Problem existiere nicht, niemand könne allein durch den Empfang einer Nachricht gehackt werden, weil ein Nutzer zuerst einen Dienst eines Dritten starten musste, und selbst das sei serverseitig vollständig behoben; sein Beitrag erschien vor NebuSecs Behauptung. NebuSec hält die Einzelheiten zu den Fehlern vorerst zurück und sagt nicht, worauf der Code zugreifen konnte. Im veröffentlichten Quellcode von 13.2.2 blockiert der Filter neue Prozesse, protokolliert die anderen aufgeführten Aufrufe aber nur, wie The Hacker News feststellte."
---

## Hintergrund

Im November 2026 führte Telegram Widgets ein: kleine interaktive Blöcke, die Bots in Chatnachrichten senden. Laut der Dokumentation von Telegram läuft das JavaScript eines Widgets auf dem Gerät des Nutzers in QuickJS, einer kleinen JavaScript-Engine, nie in einem Browser, in einer Sandbox ohne Netzwerkzugriff, und im Produktivdienst funktionieren Widgets derzeit nur im privaten Chat mit dem Bot; der Rest funktioniert auf dem Testserver von Telegram.

## Was geschah

Bots konnten in der Woche vor dem 17. November damit beginnen, Widgets zu senden, berichtet The Hacker News. Zwei Tage später veröffentlichte ein Konto namens V12 auf X ein Video mit der Behauptung, jede Telegram-Nachricht könne nun genutzt werden, um aus der Ferne Code auszuführen. Telegram erklärte, das Problem dieser ersten Vorführung sei behoben und die Korrektur habe alle Nutzer erreicht.

Am 12. November 2026 veröffentlichte Telegram den Quellcode von Telegram for Android 13.2.2 (7303). Darin läuft die Widget-Engine als separater Dienst in einem isolierten Prozess; ein Kommentar im Manifest der App lautet „keine Berechtigungen, Dateien oder Netzwerk; ein Prozess für jedes Widget“. Die Engine erhielt außerdem einen seccomp-Filter, der die Systemaufrufe des Prozesses blockieren oder protokollieren kann.

Am 13. November schrieb Pavel Durov, Geschäftsführer von Telegram, über die „angebliche RCE in neuen TG-Widgets für Android/Windows“: „Das Problem existiert nicht. Niemand konnte allein durch den Empfang einer Nachricht gehackt werden. Man musste zuerst aktiv einen Dienst eines Drittanbieters starten.“ Er fügte hinzu, selbst das sei serverseitig vollständig gepatcht.

Später veröffentlichte ein Sicherheitsunternehmen, NebuSec, eine technische Analyse, nach der seine Forscher auf zwei Wegen Code außerhalb des neuen Filters zur Ausführung brachten: einmal über einen Widget-Fehler, den der Filter nicht abdeckt, und einmal durch die Verkettung eines Widget-Fehlers mit einem Fehler im Kernel des Telefons. In ihrem Video umgeht ein Widget eines Bots auf 13.2.2 (7303) den Filter und öffnet den Taschenrechner des Telefons; sie führten es auf einem Testserver von Telegram aus, da im Live-Dienst nur zugelassene Bots Widgets senden können. The Hacker News berichtete am 17. November darüber.

## Wer betroffen ist

Nutzer von Telegram für Android (und laut Durovs Beitrag der Windows-App), die von Bots Widgets erhalten. Ein Mitwirkender am Projekt telegram-bot-api schrieb, allgemeinen Bots sei die Nutzung von Widgets derzeit nicht einmal in privaten Chats erlaubt; The Hacker News fand keine spätere Mitteilung, dass diese Einschränkung aufgehoben worden sei.

## Was man tun kann

Der Geschäftsführer von Telegram sagt, das Problem sei auf den Servern von Telegram vollständig gepatcht. Kaspersky erklärte, wie The Hacker News berichtet, es habe beim Besuch einiger Telegram-Kanäle eine mutmaßliche Ausnutzung einer Widget-Lücke festgestellt, bei der ein Skript die Schadsoftware WebRAT herunterlud, und riet, Widgets nicht auszuführen, bis eine Korrektur veröffentlicht ist. Seine Warnung nennt weder die Lücke noch die betroffene Version.

## Was umstritten oder unbekannt ist

Durov sagt, das Problem existiere nicht; sein Beitrag erschien vor der Vorführung von NebuSec. NebuSec hält die Details zurück, nennt keine CVE, sagt nicht, ob es die Fehler an Telegram gemeldet hat, und nicht, was sein Code über das Öffnen des Taschenrechners hinaus erreichen konnte oder ob der Nutzer zuerst den Bot starten oder auf das Widget tippen musste. The Hacker News stellte fest, dass der Filter im veröffentlichten Quellcode von 13.2.2 auf einen Audit-Modus gesetzt ist: Er blockiert weiterhin das Starten neuer Programme oder Prozesse, protokolliert die anderen aufgeführten Aufrufe aber nur und lässt sie zu. Der veröffentlichte Code bestätigt das, mit dem Kommentar „vorerst Audit“. Ob die Version, die Menschen installieren, dieselbe Einstellung verwendet, ist nicht belegt, und eine korrigierte Version ist nicht aufgeführt. Der Bericht von Kaspersky bringt die beobachtete Aktivität mit keiner der beiden Vorführungen in Verbindung.

## Quellen

- Telegram, [update to 13.2.2 (7303)](https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335), Repository Telegram-Android auf GitHub, 12. November 2026.
- The Hacker News, [Researchers Claim Two RCE Exploits That Bypass Telegram's New Android Defenses](https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html), 17. November 2026.
- Pavel Durov, [Beitrag in seinem Telegram-Kanal](https://t.me/s/durov/560), 13. November 2026.
- Telegram, [Telegram Widgets](https://core.telegram.org/bots/widgets), gelesen am 21. Dezember 2026.
