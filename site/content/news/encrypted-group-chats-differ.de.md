---
title: "Signal, WhatsApp: In Gruppen sehen nicht immer alle dasselbe"
date: 2026-12-27
categories: ["flaws"]
params:
  source: "Vortrag auf dem 40C3 (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co"
  source2: "Gegenhuber et al. (USENIX Security 2026)"
  link2: "https://arxiv.org/abs/2607.27510"
  what: "In Gruppenchats bei Signal, WhatsApp, iMessage und Threema kann ein Mitglied mit einer veränderten App anderen Mitgliedern unterschiedliche Nachrichten oder Umfrageergebnisse zeigen, und die Apps warnen davor nicht deutlich. Forscher aus Österreich beschrieben das im Juli in einem Paper und führten es am 27. Dezember auf dem Kongress 40C3 in Hamburg erneut vor. Die Verschlüsselung ist nicht gebrochen, und kein Außenstehender kann auf diesem Weg mitlesen. Alle vier Hersteller haben den Eingang der Befunde bestätigt. Laut dem Vortrag haben WhatsApp und Threema einige Punkte in ihren eigenen Apps behoben, aber niemand hat das Design hinter dem Problem geändert."
  why: "Ende-zu-Ende-Verschlüsselung schützt den Inhalt einer Nachricht vor Außenstehenden. Sie verspricht nicht, dass alle in einer Gruppe dieselbe Nachricht bekommen. In solchen Gruppen werden Treffen verabredet, Abstimmungen durchgeführt und Entscheidungen getroffen, und was man sieht, hält man für das, was alle anderen sehen. Die Gefahr geht nicht nur von einem unehrlichen Mitglied aus: Wer das Gerät eines Mitglieds übernommen hat, kann dasselbe tun."
  disputed: "Ob das ein Fehler ist, der behoben werden muss, sehen Hersteller und Forscher unterschiedlich. Laut dem Vortrag sagt Apple, es funktioniere wie vorgesehen, und Signal sagt, es werde das vorerst nicht beheben, wobei Änderungen möglich sind, wenn es seine Gruppen überarbeitet. Keine der Quellen berichtet von einer Gruppe, die außerhalb der eigenen Tests und Vorführungen der Forscher so getäuscht wurde."
---

## Hintergrund

Signal, WhatsApp, iMessage und Threema verschlüsseln Gruppenchats alle Ende-zu-Ende. Dass eine solche Verschlüsselung allein nicht sicherstellt, dass alle Mitglieder dieselbe Unterhaltung sehen, ist Fachleuten seit 2009 bekannt, sagen die Forscher. Seitdem sind die Gruppen gewachsen, und Umfragen kamen hinzu: iMessage und Signal bekamen sie 2025 als letzte der vier.

## Was geschah

**Das Paper.** Die Forscher von der IT:U, der Universität Wien und SBA Research meldeten ihre Befunde den vier Herstellern am 6. Februar 2026 und veröffentlichten sie im Juli. In Gruppen aus ihren eigenen Konten schickte ein Mitglied mit einer veränderten App einigen diese und anderen jene Nachricht oder ließ jemanden aus. Die anderen benutzten die offiziellen Apps, die keine deutliche Warnung zeigten.

**Umfragen.** Wer eine Umfrage startet, kann einigen Mitgliedern eine andere Frage stellen oder in einem Teil der Apps die Reihenfolge der Antworten vertauschen. Stimmen zählen dann für etwas, das die abstimmende Person nicht gemeint hat. Bei Threema kann die erstellende Person beim Schließen der Umfrage auch ein falsches Ergebnis verschicken.

**Der Vortrag.** Auf dem 40C3 traten mehr als 200 Menschen aus dem Publikum einer Testgruppe auf Signal bei. Verschiedene Teilnehmende sahen in derselben Nachricht unterschiedliche Inhalte, berichtet heise online.

**Die Antworten der Hersteller im Juli,** wie das Paper sie wiedergibt: Meta, dem WhatsApp gehört, zahlte eine Prämie von 1.000 US-Dollar und wollte Punkte in der eigenen App beheben. Threema hatte dasselbe vor, aber in naher Zukunft keine Änderung am Design. Apple plante vorerst keine Änderungen. Signal sagte, eine einheitliche Sicht sei heute kein ausdrückliches Sicherheitsziel, die laufende Überarbeitung der Gruppenchats könne sie aber näher rücken lassen.

**Im Dezember** hatten WhatsApp und Threema dem Vortrag zufolge einige Punkte in ihren eigenen Apps behoben und werden das Design nicht ändern. Apple nennt das Verhalten beabsichtigt. Signals Antwort lautet „won't fix, yet“, also vorerst keine Korrektur; die Forscher sind weiter mit Signal in Kontakt.

**Frühere Arbeiten.** Dasselbe Team hatte gezeigt, dass jeder, der eine Telefonnummer kennt, Nutzer von Signal oder WhatsApp unbemerkt anpingen kann. Das verrät, wann ein Telefon online ist und wie viele Geräte die Person nutzt. Laut dem Vortrag und heise online funktioniert es weiterhin. Das Team hatte außerdem durch das Ausprobieren von Telefonnummern 3,5 Milliarden WhatsApp-Konten gezählt; WhatsApp hat solche Abfragen seither begrenzt.

## Wer betroffen ist

Menschen in Gruppenchats bei einem der vier Messenger. Der Angreifer muss Mitglied der Gruppe sein oder das Gerät eines Mitglieds kontrollieren. Die Forscher sagen, dass es vor allem in großen Gruppen darauf ankommt, denen man oft über einen Link beitritt und in denen nicht jedem Mitglied zu trauen ist.

## Was man tun kann

Nicht viel: Die Quellen nennen keine Einstellung, die das verhindert. Was bleibt, ist Vorsicht.

- Bei einer Abstimmung oder Entscheidung, auf die es ankommt, die anderen auf einem anderen Weg fragen, persönlich oder in einem Anruf, was sie sehen: die Frage, die Antworten und das Ergebnis.
- Eine Umfrage in einem Gruppenchat nicht als Beweis dafür behandeln, was die Gruppe entschieden hat.
- Zustimmung anderer unter einem Link sagt wenig. Im Beispiel des Papers bezog sie sich auf einen anderen, harmlosen Link.

Die Forscher raten nicht von verschlüsselten Messengern ab. Die Beschreibung des Vortrags nennt die Verschlüsselung eine gute Sache, nur eben nicht das Ende der Geschichte.

## Was umstritten oder unbekannt ist

heise online gibt die Antworten der Hersteller etwas anders wieder: Dort haben WhatsApp und Signal einzelne Fehler behoben, während Apple und Threema die Befunde nur zur Kenntnis nahmen. Die Darstellung oben folgt den Worten der Forscher selbst.

Das Paper schlägt Änderungen vor, mit denen Signal und WhatsApp ihre Nutzer zumindest warnen könnten. Laut dem Vortrag wurde keine davon übernommen. Ob jemand die Methode gegen eine echte Gruppe eingesetzt hat, sagen die Quellen nicht. Protokolldateien können laut den Forschern Spuren enthalten, aber kaum jemand sieht sie sich an.

## Quellen

- Aljosha Judmayer und Gabriel Gegenhuber, [End-to-End Encryption is not the End of the Story: Security and Privacy Issues in Signal, WhatsApp & Co.](https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co), Vortrag auf dem 40C3, 27. Dezember 2026.
- Gabriel K. Gegenhuber und andere, [Send and Pretend: Exploiting Transcript Consistency Issues in End-to-End Encrypted Group Chats](https://arxiv.org/abs/2607.27510), 29. Juli 2026, mit [dem vollständigen Text](https://arxiv.org/html/2607.27510).
- USENIX Security 2026, [die Seite des Papers](https://www.usenix.org/conference/usenixsecurity26/presentation/gegenhuber), August 2026.
- heise online, [40C3: Why encrypted group chats offer a false sense of security](https://www.heise.de/en/news/40C3-Why-encrypted-group-chats-offer-a-false-sense-of-security-11572190.html), 28. Dezember 2026.
