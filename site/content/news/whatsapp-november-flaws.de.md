---
title: "WhatsApp behebt drei Schwachstellen; eine in der Android-App wurde womöglich mit Betrugsnachrichten genutzt"
date: 2026-11-20
categories: ["flaws"]
params:
  head: "WhatsApp behebt drei Lücken, eine womöglich ausgenutzt"
  source: "WhatsApp"
  link: "https://www.whatsapp.com/security/advisories/2026"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html"
  what: "WhatsApps Sicherheitshinweis vom November nennt drei Schwachstellen. In WhatsApp und WhatsApp Business für Android vor 2.26.17.4 konnte eine präparierte Antwort auf eine Anzeige, die in einem Chat angezeigt wurde, das Telefon dazu bringen, Medien vom Server eines Angreifers zu laden und so seine IP-Adresse preiszugeben. Eine weitere Android-Schwachstelle, behoben in 2.26.35.74, ließ eine präparierte Nachricht aus einem inoffiziellen Client nach dem Antippen lokale WhatsApp-Dateien löschen. Die dritte betraf die Art, wie die Apps die Server von Meta AI prüfen."
  why: "WhatsApp beschreibt die erste Schwachstelle als wirksam, wenn die Nachricht im Chat angezeigt wird, und nennt kein Antippen. Die US-Behörde CISA nahm sie am 9. Dezember in ihre Liste ausgenutzter Schwachstellen auf, und WhatsApp rät, die App aktuell zu halten."
  disputed: "WhatsApp formuliert selbst vorsichtig: Die Schwachstelle sei möglicherweise mit Spam-Nachrichten missbraucht worden. Ein Sprecher sagte, man glaube, ein Betrüger habe sie genutzt, um Betrugsnachrichten glaubwürdiger wirken zu lassen, ohne zu sagen, wie viele Menschen betroffen waren oder mit welchem Erfolg. Für die beiden anderen Schwachstellen hat WhatsApp nach eigenen Angaben keine Hinweise auf Ausnutzung gesehen."
---

## Hintergrund

WhatsApp veröffentlicht Sicherheitshinweise, die behobene Lücken mit CVE-Nummer und den betroffenen App-Versionen auflisten. Mit Anzeigen vom Typ „Click to WhatsApp“ können Unternehmen aus einer Anzeige heraus einen Chat mit einer Person beginnen; Antworten auf solche Anzeigen erscheinen in einem Chatverlauf. Eine IP-Adresse kann den ungefähren Standort und das Netz einer Person verraten.

## Was geschah

Die Seite mit den Sicherheitshinweisen von WhatsApp für 2026 führt unter „November Update“ drei Lücken auf; die Seite nennt keinen Tag, und The Hacker News berichtete am 20. November 2026 darüber.

- **CVE-2026-23871.** In WhatsApp für Android und WhatsApp Business für Android vor 2.26.17.4 wurden Links in Anzeigenantworten nicht vollständig geprüft. Schickte ein Angreifer Medien von einem Server, den er kontrollierte, während eine präparierte Click-to-WhatsApp-Anzeigenantwort in einem Chat verarbeitet und angezeigt wurde, konnte das Telefon des Ziels dem Angreifer seine IP-Adresse preisgeben. Das Sicherheitsteam von WhatsApp selbst fand sie. The Hacker News gibt ihr einen CVSS-Wert von 3,5.
- **CVE-2026-102769.** In WhatsApp für Android vor 2.26.35.74 konnte das Antippen einer präparierten Nachricht mit „Bestelldetails“, die von einem inoffiziellen Client gesendet wurde, eine SQL-Injection auslösen, die auf dem Telefon gespeicherte WhatsApp-Dateien löschte. War der Nutzer beim Eingang der Nachricht online, konnte sie außerdem über einen zeitbasierten Seitenkanal ein Bit an Information über die Chat-Datenbank preisgeben. Ein externer Forscher meldete sie über das Bug-Bounty-Programm von Meta.
- **CVE-2026-44908.** Die Apps prüften die Zertifikatskette im Verifizierer für die Confidential-Computing-Server von Meta AI nicht ordnungsgemäß, sodass jemand innerhalb der Infrastruktur von Meta die hardwarebasierte Vertrauensbasis hätte umgehen können. Betroffen waren WhatsApp für iOS vor 2.26.24.72, WhatsApp Business für iOS und WhatsApp für Mac vor 2.26.23.72, WhatsApp für Android vor 2.26.23.74 und WhatsApp Business für Android vor 2.26.23.70. Interne Forscher von Meta fanden sie.

Am 9. Dezember 2026 nahm die US-Behörde für Cybersicherheit und Infrastruktursicherheit (CISA) CVE-2026-23871 in ihren Katalog bekannter ausgenutzter Schwachstellen auf und gab den zivilen US-Bundesbehörden bis zum 23. Dezember Zeit, die Korrektur einzuspielen.

## Wer betroffen ist

Für die ersten beiden Lücken Nutzer von WhatsApp und WhatsApp Business unter Android mit Versionen, die älter sind als die oben genannten korrigierten; für die dritte Nutzer von WhatsApp unter iOS, Mac und Android mit Versionen, die älter sind als die aufgeführten.

## Was man tun kann

WhatsApp rät Nutzern, ihre Apps und Geräte aktuell zu halten. Unter Android ist die Lücke bei Anzeigenantworten ab Version 2.26.17.4 behoben und die Lücke mit „Bestelldetails“ ab 2.26.35.74. Die Beschreibung der Lücke bei Anzeigenantworten durch WhatsApp sagt, sie habe gewirkt, als die Nachricht in einem Chat verarbeitet und angezeigt wurde, und nennt kein Antippen.

## Was umstritten oder unbekannt ist

Die Formulierung von WhatsApp zur Lücke bei Anzeigenantworten ist vorsichtig: Sie „könnte in Verbindung mit bestimmten Spam-Nachrichten missbraucht worden sein“. Ein Sprecher sagte The Hacker News, die Lücke sei bei der Störung einer Betrugskampagne gefunden worden, und „wir glauben, dass ein Betrüger sie nutzte, um seine Betrugsnachricht glaubwürdiger erscheinen zu lassen“. WhatsApp sagte nicht, wie groß die Aktivität war oder ob sie Erfolg hatte. Für die Lücke mit „Bestelldetails“ sagt WhatsApp, es habe keine Belege für eine Ausnutzung in freier Wildbahn gesehen. Für die Lücke bei Meta AI sagt es, jedes gefälschte Zertifikat hätte zuerst in einem Transparenzregister eines Dritten veröffentlicht werden müssen, und das Register bestätige, dass es keine Ausnutzung gab.

## Quellen

- WhatsApp, [WhatsApp Security Advisories 2026](https://www.whatsapp.com/security/advisories/2026), November Update.
- The Hacker News, [WhatsApp Patches 3 Security Flaws, Including Android Bug Suspected of Use in Scams](https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html), 20. November 2026, aktualisiert nach dem 9. Dezember 2026.
