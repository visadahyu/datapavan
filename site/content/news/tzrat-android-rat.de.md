---
title: "ESET findet TZRat, Android-Malware, die sich als Chrome ausgibt und den Bildschirm ohne die übliche Zustimmung überträgt"
date: 2026-12-01
categories: ["malware"]
params:
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET fand TZRat, Malware, die sich als Chrome-Browser ausgibt, im September und Oktober 2026 auf Telefonen in Rumänien und den Vereinigten Arabischen Emiraten. Über die Bedienungshilfe schaltet sie die „Entwickleroptionen“ und „Debugging über WLAN“ ein, liest den Kopplungscode vom Bildschirm ab und koppelt das Telefon mit sich selbst. Danach kann sie Befehle als System-Shell ausführen und den Bildschirm mit dem Tool scrcpy übertragen, ohne Abfrage zur Bildschirmaufnahme und ohne Symbol, und sie zeichnet Tastatureingaben sowie PIN oder Muster der Displaysperre auf."
  why: "Nach der Kopplung erscheint keine weitere Berechtigungsabfrage. Gelingt die Kopplung, zeigen die Einstellungen für „Debugging über WLAN“ ein Gerät namens tz-admin@android."
  disputed: "Wie TZRat auf Telefone gelangt, ist unbekannt. ESET fand keine Spur davon in Google Play und schreibt die Malware mit mittlerer Sicherheit einer chinesischsprachigen Gruppe zu; der Name Tianze Technology in ihrem Code gehört einer echten Firma, deren Name womöglich nur geliehen ist. Kontrollpanels von TZRat und des iOS-Exploit-Kits DarkSword lagen unter derselben IP-Adresse, doch ESET fand nach eigenen Angaben keinen soliden Beweis für eine Verbindung zwischen beiden."
---
