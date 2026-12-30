---
title: "Spyware LANDFALL zielte über eine Schwachstelle in der Bildverarbeitung auf Samsung-Galaxy-Telefone"
date: 2025-11-07
categories: ["spyware", "flaws"]
params:
  head: "LANDFALL: Spyware zielte auf Samsung-Galaxy-Telefone"
  source: "Unit 42, Palo Alto Networks"
  link: "https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/"
  source2: "TechCrunch"
  link2: "https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/"
  what: "Unit 42 von Palo Alto Networks fand Android-Spyware, die in fehlerhaften Bilddateien verschickt wurde und eine im April 2025 behobene Schwachstelle von Samsung nutzte. Die Proben reichen bis Juli 2024 zurück. Der Code deutet auf Aufnahmen sowie den Diebstahl von Standort, Fotos und Nachrichten hin. Die Zustellung kam möglicherweise ohne Antippen aus; das ist nicht bestätigt."
  why: "Die Schwachstelle lag in Samsungs eigener Bildbibliothek, und die Behebung erreichte die Telefone nur über ein Sicherheitsupdate."
  disputed: "Unit 42 hat sie keinem Anbieter und keiner Regierung zugeordnet. Der Entwickler und die Zahl der Opfer sind unbekannt."
---

## Hintergrund

Telefone dekodieren Bilder automatisch, etwa um in einem Chat eine Vorschau zu zeigen, daher kann eine Lücke in einer Bildbibliothek einem präparierten Bild erlauben, Code auszuführen. Im August 2025 behob Apple CVE-2025-43300, eine Lücke in der Verarbeitung von DNG-Bildern, einem Rohfotoformat, die Angreifer Berichten zufolge ausgenutzt hatten; eine Exploit-Kette mit Apple-Geräten und WhatsApp sorgte in jenem Monat für Aufmerksamkeit. Auf der Suche nach Proben dieses iOS-Exploits fanden Forscher von Unit 42 bei Palo Alto Networks etwas anderes.

## Was geschah

Am 7. November 2025 veröffentlichte Unit 42 seine Analyse von LANDFALL, Android-Spyware, die für Samsung-Galaxy-Telefone gebaut war. Sie war in fehlerhaft aufgebauten DNG-Bilddateien versteckt, die CVE-2025-21042 ausnutzten, eine Lücke in der Bildverarbeitungsbibliothek von Samsung. Die Dateien waren im Laufe des Jahres 2024 und Anfang 2025 bei VirusTotal, einem Dienst zum Scannen auf Schadsoftware, hochgeladen worden; die frühesten stammen vom Juli 2024. Ihre Namen, etwa „WhatsApp Image 2025-02-10 at 4.54.17 PM.jpeg“, deuten darauf hin, dass sie über WhatsApp verschickt wurden. Unit 42 fand keine unbekannte Lücke in WhatsApp selbst.

Die Lücke wurde in freier Wildbahn ausgenutzt, bevor Samsung sie im April 2025 nach Berichten über Angriffe behob. Im September 2025 behob Samsung eine zweite Lücke in derselben Bibliothek, CVE-2025-21043. Unit 42 bezeichnet LANDFALL als Spyware in kommerzieller Qualität. Der analysierte Teil, ein Loader, kann Angaben zu Gerät und SIM sammeln und weitere Komponenten laden; sein Code deutet auf das Aufzeichnen von Mikrofon und Anrufen, die Standortverfolgung und das Abgreifen von Fotos, Kontakten, Anrufliste, Nachrichten, Dateien und Browserverlauf hin. Unit 42 konnte die späteren Stufen nicht beschaffen, daher sind diese Fähigkeiten im Code gelesen und nicht alle im Betrieb beobachtet.

## Wer betroffen ist

Samsung-Galaxy-Telefone. Der Code der Spyware nennt die Serien Galaxy S22, S23 und S24, das Z Fold4 und das Z Flip4. Itay Cohen von Unit 42 sagte TechCrunch, die Lücke könne auch auf anderen Galaxy-Modellen bestanden und Android 13 bis 15 betroffen haben. Daten von VirusTotal deuten auf mögliche Ziele im Irak, im Iran, in der Türkei und in Marokko hin; das nationale CERT der Türkei, USOM, führte IP-Adressen der Server von LANDFALL als bösartig. Unit 42 beschreibt es als gezielte Aktivität im Nahen Osten, und Cohen nannte es einen Präzisionsangriff auf bestimmte Personen, keine massenhaft verbreitete Schadsoftware.

## Was man tun kann

Unit 42 sagt, die Lücke sei seit April 2025 gepatcht, daher bestehe für aktuelle Samsung-Nutzer kein fortdauerndes Risiko, und die Korrektur vom September 2025 biete zusätzlichen Schutz gegen diese Art von Angriff.

## Was umstritten oder unbekannt ist

Unit 42 konnte LANDFALL keinem bekannten Spyware-Anbieter und keiner Regierung zuordnen. Es weist darauf hin, dass seine Server und Domainmuster denen von Stealth Falcon ähneln, einer Gruppe, die zuvor bei Angriffen auf Menschen im Nahen Osten beobachtet wurde, und dass sich die Spyware „Bridge Head“ nennt, ein Name, den mehrere Spyware-Firmen für ihre Loader verwenden, sagt aber, dass beides keine direkte Verbindung ist. Ob die Auslieferung ohne jedes Tippen des Opfers auskam, ist nicht bestätigt: Unit 42 sagt, dabei sei möglicherweise eine Zero-Click-Auslieferung im Spiel gewesen. Wer die Spyware entwickelt hat und wie viele Menschen ins Visier genommen wurden, ist nicht bekannt. Samsung antwortete TechCrunch nicht.

## Quellen

- Unit 42, Palo Alto Networks, [LANDFALL: New Commercial-Grade Android Spyware in Exploit Chain Targeting Samsung Devices](https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/), 7. November 2025.
- TechCrunch, ['Landfall' spyware abused zero-day to hack Samsung Galaxy phones](https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/), 7. November 2025.
