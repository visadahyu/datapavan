---
title: "Google behebt eine bereits für Angriffe ausgenutzte Lücke in Chrome, in Version 157.0.8103.50"
date: 2026-11-09
categories: ["flaws"]
params:
  head: "Chrome 157.0.8103.50 behebt bereits ausgenutzte Lücke"
  source: "Google Chrome Releases"
  link: "https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html"
  source2: "SOCRadar"
  link2: "https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/"
  what: "Google erklärte, es wisse, dass für CVE-2026-125350, eine Use-after-free-Lücke in Chromes XML-Verarbeitung, ein Exploit im Umlauf ist, und behob sie am 9. November in Chrome 157.0.8103.50, auch in Chrome für Android. Die US-Behörde CISA nahm sie am 10. November in ihre Liste ausgenutzter Schwachstellen auf."
  why: "Andere Browser auf Basis von Chromium tragen den verwundbaren Code, bis ihre eigenen Hersteller die Korrektur ausliefern."
  disputed: "Google hat nicht gesagt, wer angegriffen wurde oder wie der Exploit zugestellt wird, und kann Einzelheiten zum Fehler zurückhalten, bis die meisten Nutzer aktualisiert haben."
---

## Hintergrund

Ein Zero-Day ist eine Lücke, die Angreifer ausnutzen, bevor eine Korrektur verfügbar ist. Chrome verarbeitet wie andere Browser XML-Dokumente und kann sie mit XSLT-Stylesheets umwandeln. Ein Use-after-free ist ein Speicherfehler: Das Programm nutzt Speicher weiter, nachdem es ihn freigegeben hat, was einem Angreifer, der bestimmt, was diesen Speicher füllt, erlauben kann, den Zustand des Browsers zu verfälschen, wie SOCRadar erklärt.

## Was geschah

Am Montag, dem 9. November 2026, aktualisierte Google den Stable-Kanal von Chrome auf 157.0.8103.50/.51 für Windows und Mac und auf 157.0.8103.50 für Linux, mit neun Sicherheitskorrekturen. Eine davon, CVE-2026-125350, ist als „Hoch“ eingestuft und nur als „Use after free in XML“ beschrieben. Google schrieb: „Google ist bekannt, dass ein Exploit für CVE-2026-125350 in freier Wildbahn existiert.“ Laut den Versionshinweisen wurde die Lücke von zwei Seiten gemeldet, die zweite anonym am 6. November.

Am selben Tag veröffentlichte Google Chrome 157.0.8103.50 für Android, das in den folgenden Tagen über Google Play verteilt wurde; laut Google enthalten Android-Versionen dieselben Sicherheitskorrekturen wie die entsprechenden Desktop-Versionen, sofern nicht anders angegeben.

SOCRadar, ein Unternehmen für Bedrohungsanalyse, berichtete am 11. November, dass die US-Behörde für Cybersicherheit und Infrastruktursicherheit (CISA) die Lücke am 10. November in ihren Katalog bekannter ausgenutzter Schwachstellen aufgenommen und den zivilen US-Bundesbehörden den 24. November als Frist für die Behebung gesetzt hatte. Es nannte die Lücke den achten 2026 ausgenutzten Zero-Day in Chrome. Anhand der öffentlichen Korrektur in Chromium führt SOCRadar den Fehler auf die in Chrome mitgelieferte Kopie von libxslt zurück, der Bibliothek, die XSLT-Stylesheets anwendet; Google hat diese Lesart nicht bestätigt.

## Wer betroffen ist

Chrome vor 157.0.8103.50 auf Android, Windows, Mac und Linux sowie vor 156.0.8078.96 im Extended-Stable-Kanal für Windows und Mac. SOCRadar weist darauf hin, dass die ersten Builds von Chrome 157, am 3. November als 157.0.8103.38/.39 veröffentlicht, noch anfällig sind. Jeder auf Chromium basierende Browser enthält den anfälligen Code, bis sein Hersteller die Korrektur ausliefert: SOCRadar berichtet, dass Vivaldi auf den 10. November datierte Updates für Desktop und Android auslieferte, während Microsoft, Brave und Opera damals noch keine Version öffentlich mit dieser Lücke in Verbindung gebracht hatten.

## Was man tun kann

Aktualisieren Sie Chrome auf 157.0.8103.50 oder neuer; unter Android über Google Play. SOCRadar weist darauf hin, dass Chrome Updates im Hintergrund herunterlädt, die Korrektur aber erst nach einem Neustart des Browsers wirkt. Wer einen anderen Chromium-basierten Browser nutzt, sollte die Versionshinweise dieses Browserherstellers prüfen, statt anzunehmen, dass eine aktuelle Version die Korrektur enthält.

## Was umstritten oder unbekannt ist

Google hat weder die Angreifer noch ihre Ziele oder das Ausmaß der Angriffe genannt und nicht erklärt, wie der Exploit ausgeliefert wird. SOCRadar hält präparierte Webinhalte für den wahrscheinlichsten Weg, nennt das aber eine Schlussfolgerung, und weist darauf hin, dass Google nicht gesagt hat, ob die Angriffe diese Lücke mit einer zweiten kombinierten, um aus der Sandbox von Chrome auszubrechen. Google erklärt, der Zugang zu Fehlerdetails könne eingeschränkt bleiben, bis die meisten Nutzer aktualisiert haben, und länger, wenn der Fehler in einer Bibliothek Dritter steckt, die andere Projekte nutzen und noch nicht korrigiert haben; SOCRadar berichtete, dass bis zum 11. November keine Korrektur der ursprünglichen Bibliothek libxslt veröffentlicht worden war. Ob andere Software, die libxslt einbindet, dieselbe Lücke hat, ist nicht bestätigt.

## Quellen

- Google Chrome Releases, [Stable Channel Update for Desktop](https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html), 9. November 2026.
- SOCRadar, [CVE-2026-125350: Google Fixes Exploited Chrome XML Zero-Day](https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/), 11. November 2026.
- Google Chrome Releases, [Chrome for Android Update](https://chromereleases.googleblog.com/2026/11/chrome-for-android-update_01533302390.html), 9. November 2026.
