---
title: "GreedyRat macht billige Android-TV-Boxen zu Proxys und zu vermieteten virtuellen Telefonen"
date: 2026-11-30
categories: ["malware"]
params:
  head: "GreedyRat macht billige Android-TV-Boxen zu Proxys"
  source: "XLab, Qianxin"
  link: "https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/"
  source2: "Security Affairs"
  link2: "https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html"
  what: "Qianxins XLab berichtete über ein Botnetz, das die Bandbreite infizierter Android-TV-Boxen über durchschnittlich 6 bis 8 Dienste zur Bandbreitenteilung pro Box verkauft und darauf virtuelle Telefone zur Miete betreibt. Ein Konto der Betreiber zeigte am 28. September mehr als 450.000 aktive Geräte, fast alle an Heimanschlüssen; Brasilien hatte den größten Anteil an den DNS-Anfragen. Zu den infizierten Modellen gehören die Boxen T95MAX, T95N, MXQ PRO, A95X F3 und HK1 RBOX sowie der Projektor hy320."
  why: "Die Infektion kann mit dem Gerät kommen: Ein Box-Modell lud die Malware mit einem Firmware-Update herunter, und die Gruppe verkauft auch eigene Boxen."
  disputed: "XLab hat die Infektion über das Firmware-Update nicht nachvollzogen und kann nicht sagen, ob der Server eines Herstellers kompromittiert wurde oder ein Hersteller beteiligt war; die aufgeführten MAC-Adresspräfixe zeigten nicht, dass ihre Inhaber beteiligt sind. Die Gerätezahlen sind seine Schätzungen. Partnerbehörden übernahmen am 9. November eine zentrale Domain, doch XLab warnt, dass die Betreiber über Update-Kanäle die Kontrolle zurückgewinnen können."
---

## Hintergrund

Manche Dienste zahlen Menschen ein kleines „passives Einkommen“ dafür, dass sie ihre Internetverbindung teilen; XLab, das Labor für Bedrohungsforschung des chinesischen Sicherheitsunternehmens Qianxin, merkt an, dass ihr Geschäft in Wirklichkeit ein Residential-Proxy-Netz ist, das Zugang über gewöhnliche Heimanschlüsse verkauft. Proxyjacking ist die Nutzung solcher Dienste auf einem Gerät ohne Erlaubnis seines Besitzers. Günstige Android-TV-Boxen, die an einen Fernseher angeschlossen werden, sind ein häufiges Ziel von Botnetzen.

## Was geschah

Am 14. Juli 2026 erfasste XLab ein verdächtiges Programm namens „daemon12138“. Es erwies sich als eine neue Art von Botnetz für Android-TV-Boxen, das XLab GreedyRat nannte, weil es auf jedes infizierte Gerät sechs bis acht Bandbreiten-Sharing-Kits packt, aus 15 verschiedenen Kits, die es fand, darunter Pawns und Repocket. XLab veröffentlichte seinen Bericht am 30. November 2026.

GreedyRat verdient auf mehrere Arten Geld: Es verkauft die Bandbreite der Boxen über diese Dienste, ohne Wissen der Besitzer; es verkauft Residential Proxys und „Cloud-Telefone“ direkt an Kunden; und es klickt auf Anzeigen. Die Cloud-Telefone sind virtuelle Android-Telefone, die es in den infizierten Boxen mit QEMU oder Docker betreibt, für Aktivitäten wie vorgetäuschtes Engagement, Account-Farming und Finanzbetrug. XLab sagt, es sei das erste Mal, dass eine Cloud-Phone-Farm gesehen wird, die auf einer großen Zahl echter, kompromittierter Geräte aufgebaut ist. Seine Proben unterstützen auch DDoS-Angriffe. Die Gruppe betreibt eine eigene Verkaufsplattform für Android-Boxen, beworben mit dem Satz „unsere Boxen verdienen Geld für Sie“, über die sie die Schadsoftware vorinstallieren kann.

XLab fand die ersten Proben vom August 2023; eine Befehlsdomain wird seit November 2022 aufgelöst. Über die Statistiken der Konten bei den Diensten zählte es am 28. September 2026 mehr als 450.000 aktive infizierte Geräte allein über ein Konto, 97,9 % davon an Heimanschlüssen, und sammelte mehr als 660.000 Netzwerkadressen (MAC) von Geräten. Am 9. November 2026 übernahmen laut XLab Partnerbehörden die Kerndomain aibigdatausa, und die Betreiber verloren vorübergehend die Kontrolle.

## Wer betroffen ist

Besitzer von Android-TV-Boxen. XLab bestätigte Infektionen auf den Boxen T95MAX, T95N, MXQ PRO, A95X F3 und HK1 RBOX und dem Projektor hy320 mit TXCZ-Firmware. 2025 stellte ein Nutzer in den XDA-Foren fest, dass eine Box A95X F3 Air automatisch ein Firmware-Update, A95X_F3_AIR_M-9.0.0-202502281521, herunterlud, das die Schadsoftware enthielt. Nach DNS-Anfragen waren die Länder mit den meisten Infektionen Brasilien (19,4 %), Südafrika, Kolumbien, Venezuela, Argentinien, Spanien, die USA, Ecuador, Usbekistan und Chile; bei der genutzten Bandbreite lagen die USA an erster Stelle.

## Was man tun kann

XLab schlägt Besitzern von Android-Boxen vor zu prüfen, ob die MAC-Adresse ihres Geräts mit einem von vier Präfixen beginnt, die es bei 83,4 % der infizierten Geräte fand: c4:2a:fe, cc:f3:05, 00:1a:79 oder 68:1d:ef. Ist das der Fall und ruckelt die Box oft ohne erkennbaren Grund, rät es zur Vorsicht und dazu, die technischen Angaben in seinem Bericht für weitere Prüfungen zu nutzen. Security Affairs merkt an, dass eine Infektion schon vor dem Kauf eines Geräts geschehen kann.

## Was umstritten oder unbekannt ist

XLab hat die Infektion über das Firmware-Update nicht nachvollzogen und kann daher nicht sagen, ob der Update-Server des Herstellers kompromittiert wurde oder der Hersteller selbst GreedyRat betreibt. Es betont, dass die MAC-Präfixe nicht bedeuten, dass die Unternehmen, die sie registriert haben, beteiligt sind, da Auftragsfertigung und White-Label-Verkauf in der Boxen-Branche verbreitet sind. Die Zahl von 450.000 stammt nur aus einem Konto; vorsichtig beschreibt XLab das Botnetz mit mehr als 100.000 täglich aktiven Geräten. Es warnt, dass die Betreiber trotz der Übernahme der Kerndomain über den Update-Kanal der Boxen neue Proben verteilen und die Kontrolle zurückgewinnen können und dass gängige Sicherheitsprodukte die Proben von GreedyRat schlecht erkennen.

## Quellen

- XLab, Qianxin, [Greedyrat Turns Android TV Boxes Into a Money-Printing Cloud Phone Farm & Proxyjacking Empire](https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/), 30. November 2026.
- Security Affairs, [GreedyRat Malware Uses Android TV Boxes for Proxy Fraud and Cloud Phone Farms](https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html), 2. Dezember 2026.
