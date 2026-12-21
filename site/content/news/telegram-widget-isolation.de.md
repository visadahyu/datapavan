---
title: "Telegram isoliert die Nachrichten-Widgets von Bots unter Android nach einer gemeldeten Lücke, die sein Chef bestreitet"
date: 2026-11-12
categories: ["flaws"]
params:
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Mit Telegrams neuen Widgets können Bots kleine Programme senden, die in einem Chat auf dem Gerät des Nutzers laufen. Zwei Tage nachdem Bots sie senden konnten, veröffentlichte ein Konto namens V12 ein Video mit der Behauptung, nun könne jede Nachricht Code ausführen. Telegrams veröffentlichter Quellcode für Android 13.2.2 verlegte die Widget-Engine daraufhin in einen eigenen, isolierten Prozess mit einem Filter für Systemaufrufe. Die Sicherheitsfirma NebuSec sagt, sie habe auf zwei Wegen Code an diesem Filter vorbeigebracht, vorgeführt auf einem Testserver."
  why: "Der Widget-Code eines Bots läuft auf dem Telefon selbst, seine Sicherheit hängt also an Telegrams Sandbox; derzeit dürfen im Live-Dienst nur zugelassene Bots Widgets senden."
  disputed: "Pavel Durov, Telegrams Chef, schrieb, das Problem existiere nicht, niemand könne allein durch den Empfang einer Nachricht gehackt werden, weil ein Nutzer zuerst einen Dienst eines Dritten starten musste, und selbst das sei serverseitig vollständig behoben; sein Beitrag erschien vor NebuSecs Behauptung. NebuSec hält die Einzelheiten zu den Fehlern vorerst zurück und sagt nicht, worauf der Code zugreifen konnte. Im veröffentlichten Quellcode von 13.2.2 blockiert der Filter neue Prozesse, protokolliert die anderen aufgeführten Aufrufe aber nur, wie The Hacker News feststellte."
---
