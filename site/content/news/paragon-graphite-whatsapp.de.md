---
title: "WhatsApp warnt etwa 90 Personen vor Spyware von Paragon; Spuren auf Android-Telefonen gefunden"
date: 2025-01-31
categories: ["spyware"]
params:
  head: "WhatsApp warnt rund 90 Personen vor Paragon-Spyware"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html"
  what: "WhatsApp benachrichtigte etwa 90 Konten, die nach seiner Einschätzung mit Graphite von Paragon ins Visier genommen wurden, darunter Journalisten und Mitglieder der Zivilgesellschaft, nachdem es einen Angriff gestoppt hatte, der ohne Antippen auskam. Citizen Lab berichtete später von Anzeichen einer Infektion auf Android-Telefonen in Italien."
  why: "Citizen Lab weist darauf hin, dass die Protokolle von Android lückenhaft sind; keine Spur zu finden beweist also nicht, dass ein Telefon nie infiziert war."
  disputed: "Der Vorsitzende von Paragon sagte, die Zusammenfassung von Citizen Lab enthalte mehrere Ungenauigkeiten, ohne sie zu benennen. Italiens Regierung bestritt zunächst, davon zu wissen, bestätigte dann, dass sie Kunde von Paragon sei und ihr Nachrichtendienst Graphite genutzt habe, und bestritt, Journalisten ins Visier genommen zu haben."
---

## Hintergrund

Paragon Solutions wurde 2019 in Israel gegründet und verkauft Regierungen eine Spyware namens Graphite. Es stellt sich als anders dar als Anbieter wie die NSO Group, mit Vorkehrungen gegen Missbrauch; ein leitender Manager sagte 2021, es werde nur an Regierungen verkaufen, die die Grundrechte achten, wie Citizen Lab anmerkt. Im Dezember 2024 wurde es von der US-Investmentgruppe AE Industrial Partners gekauft, berichtet The Hacker News.

## Was geschah

Citizen Lab kartierte eine Serverinfrastruktur, die es Graphite zuordnet, und teilte die Details mit Meta, das sie als entscheidend für seine Untersuchung bezeichnete. WhatsApp fand und stoppte daraufhin einen Exploit von Paragon, der keine Handlung des Ziels erforderte. The Hacker News berichtet, dass WhatsApp den Angriff im Dezember 2024 unschädlich machte und vermutlich eine präparierte PDF-Datei beteiligt war, die an Menschen geschickt wurde, die zu WhatsApp-Gruppen hinzugefügt worden waren. Am 31. Januar 2025 benachrichtigte WhatsApp etwa 90 Konten, die es für Ziele hielt, darunter Journalisten und Angehörige der Zivilgesellschaft, in mehr als zwei Dutzend Ländern, und schickte Paragon eine Unterlassungsaufforderung.

Am 19. März 2025 veröffentlichte Citizen Lab „Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations“. Es analysierte die Android-Telefone von drei Menschen in Italien, die die Benachrichtigung von WhatsApp erhalten hatten: eines Journalisten und zweier Personen einer Organisation, die Migranten auf See rettet. Mithilfe einer forensischen Android-Spur, die es BIGPRETZEL nennt und die laut Bestätigung von WhatsApp nach dessen Einschätzung mit Paragon in Verbindung steht, fand Citizen Lab Anzeichen einer Infektion auf zwei der drei Telefone. Auf einem lief die Spyware an mehreren Tagen zwischen dem 22. Dezember 2024 und dem 31. Januar 2025 und hatte außerdem zwei weitere Apps infiziert, darunter eine beliebte Messenger-App. Der Bericht identifiziert zudem mutmaßliche Graphite-Einsätze in Australien, Kanada, Zypern, Dänemark, Israel und Singapur sowie mögliche Verbindungen zur Ontario Provincial Police in Kanada.

## Wer betroffen ist

WhatsApp-Nutzer, die WhatsApp benachrichtigte, in vielen Ländern; die italienische Regierung erklärte, sieben italienische Staatsbürger seien darunter und die betroffenen Telefonnummern seien mehreren europäischen Ländern zuzuordnen. Die forensischen Befunde von Citizen Lab betreffen Android-Telefone in Italien. Es analysierte außerdem das iPhone einer Person, die eng mit den italienischen Zielen zusammenarbeitete und eine Bedrohungsbenachrichtigung von Apple erhalten hatte, und fand einen Versuch vom Juni 2024, es mit neuartiger Spyware zu infizieren, den Apple nach eigenen Angaben in iOS 18 gepatcht hat; ob dieser Versuch von Paragon stammte, ist nicht belegt.

## Was man tun kann

WhatsApp informierte die betroffenen Nutzer und gab ihnen Hinweise, wie sie sich schützen können, berichtet The Hacker News. Citizen Lab bot benachrichtigten Menschen aus der Zivilgesellschaft eine freiwillige forensische Analyse an. Citizen Lab warnt, dass die Protokolle von Android lückenhaft sind: Wird auf einem Telefon keine BIGPRETZEL-Spur gefunden, zeigt das nicht, dass es nicht gehackt wurde, da die betreffenden Protokolle möglicherweise nicht erfasst oder überschrieben wurden.

## Was umstritten oder unbekannt ist

Der Executive Chairman von Paragon sagte Citizen Lab, die Zusammenfassung seines Berichts enthalte „mehrere Ungenauigkeiten“, nannte aber selbst auf Nachfrage keine. Die italienische Regierung bestritt am 6. Februar 2025 zunächst, davon zu wissen. Am 12. Februar bestätigte ein Minister, dass die Regierung Kundin von Paragon war, und der Direktor des Auslandsnachrichtendienstes AISE sagte vor einem parlamentarischen Ausschuss, seine Behörde habe Graphite eingesetzt, bestritt aber, Journalisten und Aktivisten ausgespäht zu haben. Die Regierung erklärte später, sie habe die Nutzung gemeinsam mit Paragon bis zum Abschluss einer Untersuchung ausgesetzt. Wer die Angriffe auf die benachrichtigten Menschen verübte und wie lange die Kampagne lief, ist nicht bekannt.

## Quellen

- Citizen Lab, [Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations](https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/), 19. März 2025.
- The Hacker News, [Meta Confirms Zero-Click WhatsApp Spyware Attack Targeting 90 Journalists, Activists](https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html), 1. Februar 2025, aktualisiert.
