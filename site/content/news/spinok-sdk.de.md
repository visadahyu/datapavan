---
title: "SpinOk-SDK mit Spyware-Funktionen in Apps mit 421 Millionen Downloads gefunden"
date: 2023-05-29
categories: ["data", "malware"]
params:
  source: "Doctor Web"
  link: "https://news.drweb.com/show/?i=14705"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/"
  what: "Doctor Web fand in 101 Apps bei Google Play ein Marketing-SDK, das Dateien auflisten und hochladen sowie den Inhalt der Zwischenablage lesen oder ersetzen konnte. Laut Doctor Web fielen diese Funktionen in einer späteren Version weg. BleepingComputer berichtet, dass von den zehn meistgeladenen aufgeführten Apps alle bis auf eine entfernt wurden."
  why: "Code, den ein Entwickler für Werbung einbaut, kann auf Ihre Dateien und Ihre Zwischenablage zugreifen, und die App selbst lässt nichts davon erkennen."
  disputed: "Es ist unklar, ob die Herausgeber der Apps wussten, was das SDK tat. Die Zahl von 421 Millionen ist eine Summe über alle Apps, und manche enthielten das Modul nur in bestimmten Versionen."
---

## Hintergrund

App-Entwickler bauen oft Software Development Kits (SDKs) anderer Unternehmen in ihre Apps ein, für Funktionen oder für Geld. Solcher Code läuft mit denselben Zugriffsrechten wie die App, in der er steckt, und der Nutzer kann ihn meist nicht sehen. SpinOk wurde als Marketing-SDK angeboten, das Nutzer mit Minispielen, Aufgaben und versprochenen Preisen und Verlosungen bei einer App halten sollte.

## Was geschah

Am 29. Mai 2023 meldete das Antivirenunternehmen Doctor Web, es habe in diesem SDK Spyware-Funktionen gefunden, und nannte es Android.Spy.SpinOk. Beim Start kontaktiert das Modul seinen Server mit vielen technischen Angaben zum Gerät, darunter Sensordaten, die ihm helfen können, einen Emulator zu erkennen und sein Verhalten zu ändern, um Forschern auszuweichen; aus demselben Grund ignoriert es die Proxy-Einstellungen des Geräts. Der Server liefert Webadressen zurück, die das Modul öffnet, um Werbebanner anzuzeigen.

Das Modul gibt dem JavaScript-Code in diesen Werbeseiten außerdem zusätzliche Fähigkeiten: die Dateien in ausgewählten Ordnern aufzulisten, zu prüfen, ob eine Datei oder ein Ordner existiert, eine Datei vom Gerät zu holen und den Inhalt der Zwischenablage zu kopieren oder zu ersetzen. Doctor Web erklärt, dass die Betreiber des Moduls so vertrauliche Informationen und Dateien erlangen können, etwa Dateien, auf die die Host-App zugreifen kann, indem sie einer Werbeseite den passenden Code hinzufügen.

Doctor Web fand das Modul und mehrere Varianten in 101 Apps bei Google Play mit insgesamt mindestens 421.290.300 Downloads und informierte Google. Zu den meistgeladenen gehörten Noizz und Zapya mit jeweils mindestens 100 Millionen Installationen sowie VFly, MVBit und Biugo mit jeweils mindestens 50 Millionen. In Zapya war das Modul nur von Version 6.3.3 bis 6.4 enthalten, nicht in der aktuellen 6.4.1. SecurityWeek berichtete, Google habe einige der Apps entfernt.

Am 15. September 2023 ergänzte Doctor Web, SpinOk habe sich gemeldet, um die Funktionen zu überprüfen, die zur Erkennung geführt hatten, und SpinOk habe dann Version 2.4.2 des Moduls veröffentlicht, die die Spyware-Funktionen nicht enthält.

## Wer betroffen ist

Android-Nutzer der Apps aus Google Play, die das Modul enthielten. Laut Doctor Web enthielten einige es zum Zeitpunkt seines Berichts noch, andere nur in bestimmten Versionen, und einige waren aus Google Play entfernt worden. Seine vollständige Liste der 101 Apps ist in seinem Bericht verlinkt.

## Was man tun kann

Die Quellen nennen keine konkreten Schritte. Die vollständige Liste von Doctor Web zeigt, welche Apps das Modul enthielten und in manchen Fällen welche Versionen, wie bei Zapya 6.3.3 bis 6.4.

## Was umstritten oder unbekannt ist

Ob die App-Entwickler wussten, was das SDK konnte, steht nicht in den Quellen. Doctor Web beschreibt, was das Modul konnte, nicht, wie oft seine Betreiber diese Funktionen nutzten oder was abgegriffen wurde. Die Zahl von 421 Millionen ist die Summe der Downloads der Apps, und einige Apps enthielten das Modul nur in einigen Versionen, daher ist sie keine Zahl betroffener Telefone. Doctor Web sagt, Version 2.4.2 von SpinOk sei frei von diesen Funktionen.

## Quellen

- Doctor Web, [Android apps containing SpinOk module with spyware features installed over 421,000,000 times](https://news.drweb.com/show/?i=14705), 29. Mai 2023, aktualisiert am 15. September 2023.
- BleepingComputer, [Bericht über die SpinOk-Apps bei Google Play](https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/), Mai 2023.
- SecurityWeek, [Spyware Found in Google Play Apps With Over 420 Million Downloads](https://www.securityweek.com/spyware-found-in-google-play-apps-with-over-420-million-downloads/), 31. Mai 2023.
