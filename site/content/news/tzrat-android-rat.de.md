---
title: "ESET findet TZRat, Android-Malware, die sich als Chrome ausgibt und den Bildschirm ohne die übliche Zustimmung überträgt"
date: 2026-12-01
categories: ["malware"]
params:
  head: "TZRat: Android-Malware gibt sich als Chrome aus"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET fand TZRat, Malware, die sich als Chrome-Browser ausgibt, im September und Oktober 2026 auf Telefonen in Rumänien und den Vereinigten Arabischen Emiraten. Über die Bedienungshilfe schaltet sie die „Entwickleroptionen“ und „Debugging über WLAN“ ein, liest den Kopplungscode vom Bildschirm ab und koppelt das Telefon mit sich selbst. Danach kann sie Befehle als System-Shell ausführen und den Bildschirm mit dem Tool scrcpy übertragen, ohne Abfrage zur Bildschirmaufnahme und ohne Symbol, und sie zeichnet Tastatureingaben sowie PIN oder Muster der Displaysperre auf."
  why: "Nach der Kopplung erscheint keine weitere Berechtigungsabfrage. Gelingt die Kopplung, zeigen die Einstellungen für „Debugging über WLAN“ ein Gerät namens tz-admin@android."
  disputed: "Wie TZRat auf Telefone gelangt, ist unbekannt. ESET fand keine Spur davon in Google Play und schreibt die Malware mit mittlerer Sicherheit einer chinesischsprachigen Gruppe zu; der Name Tianze Technology in ihrem Code gehört einer echten Firma, deren Name womöglich nur geliehen ist. Kontrollpanels von TZRat und des iOS-Exploit-Kits DarkSword lagen unter derselben IP-Adresse, doch ESET fand nach eigenen Angaben keinen soliden Beweis für eine Verbindung zwischen beiden."
---

## Hintergrund

Android Debug Bridge (ADB) ist ein Entwicklerwerkzeug, mit dem man ein Telefon von einem Computer aus steuert: Apps installieren, Shell-Befehle ausführen und mehr. Seit Android 11 kann es über WLAN arbeiten, aber erst nach einer einmaligen Kopplung, die einen Menschen erfordern soll: durch mehrere Menüs gehen, eine Abfrage bestätigen und einen auf dem Telefon angezeigten sechsstelligen Code in den Computer eingeben. Davon unabhängig erlaubt Android einer App normalerweise erst dann, den Bildschirm aufzunehmen, wenn der Nutzer in einem Dialog zustimmt, und zeigt dann ein Aufnahmesymbol.

## Was geschah

Am 1. Dezember 2026 veröffentlichte ESET seine Analyse von TZRat, einem Fernzugriffstrojaner, der zum Diebstahl von Finanzinformationen gebaut ist. ESET erhielt ihn erstmals am 22. September 2026 und sah eine weitere Variante auf Geräten in Rumänien (26. September und 3. Oktober) und in den Vereinigten Arabischen Emiraten (27. September). Er gab sich als Browser Chrome aus.

Beim Öffnen bittet TZRat den Nutzer, die Bedienungshilfe für ihn einzuschalten. Ist das gewährt, verdeckt er den Bildschirm mit einem gefälschten Ladebild von Chrome und arbeitet sich darunter selbst durch die Einstellungen: Er tippt siebenmal auf „Build-Nummer“, um die „Entwickleroptionen“ freizuschalten, schaltet „Debugging über WLAN“ ein und bestätigt die Rückfrage, öffnet den Kopplungsbildschirm, liest den sechsstelligen Code und koppelt das Telefon mit sich selbst, mithilfe einer mitgebrachten Kopplungsbibliothek. Dafür bringt er ein Sprachverzeichnis für 38 Sprachen mit und deckt 12 Versionen der Android-Oberfläche ab.

Nach der Kopplung kann er ohne weitere Berechtigungsabfrage Shell-Befehle ausführen, auf den Bildschirm tippen, sich das Recht zum Ändern geschützter Einstellungen geben, um seinen Bedienungshilfe-Zugriff wieder einzuschalten, und ADB auf einem festen Port lauschen lassen, den er an seine Betreiber weiterleitet. Über diesen Kanal führt er scrcpy aus, ein Open-Source-Werkzeug zum Spiegeln des Bildschirms, und überträgt den Bildschirm live ohne den üblichen Zustimmungsdialog oder das Aufnahmesymbol. Er nimmt mehr als 100 Befehle an, darunter Fotos aufnehmen, das Mikrofon aufzeichnen, den Standort verfolgen, Tastatureingaben mitschneiden und PIN oder Muster des Sperrbildschirms abgreifen. Er sammelt in Apps eingegebene Passwörter und kann Phishing-Seiten anzeigen. Er wehrt sich gegen die Entfernung, indem er Geräteadministrator-Rechte übernimmt und Deinstallationsversuche über die Bedienungshilfe abbricht, und spielt einen stummen Ton ab, damit Android ihn weiterlaufen lässt.

## Wer betroffen ist

Android-Telefone, auf denen ein Nutzer die gefälschte Chrome-App installiert und ihr die Bedienungshilfe gewährt hat. ESET fand sie in Rumänien und den Emiraten; ESET sagt, angesichts der Bandbreite an Sprachen und Oberflächenversionen sei kein Land und keine große Marke ausgenommen.

## Was man tun kann

ESET sagt, TZRat sei nie bei Google Play gewesen, und Google Play Protect, auf Android-Geräten mit Google-Play-Diensten standardmäßig aktiv, schütze vor bekannten Versionen. War die Kopplung erfolgreich, erscheint unter Einstellungen, „Entwickleroptionen“, „Debugging über WLAN“, „Gekoppelte Geräte“ ein Gerät namens tz-admin@android. The Hacker News merkt an, dass Nutzer, da es keinen Beleg dafür gibt, dass TZRat je bei Google Play war, dazu verleitet werden, es anderswo zu installieren, etwa über SMS-Phishing, bösartige Anzeigen oder Social Engineering, und dass der genaue Verbreitungsweg unbekannt ist.

## Was umstritten oder unbekannt ist

ESET hat nicht herausgefunden, wie TZRat verbreitet wird. Es ordnet TZRat mit mittlerer Sicherheit einer chinesischsprachigen Gruppe zu, wegen chinesischer Zeichenketten im Code und im Admin-Panel. Der Code verweist auf „Tianze Technology“, ein echtes Unternehmen, das offenbar keine Android-Apps verkauft; ESET sagt, die Betreiber nutzten möglicherweise seinen Namen. Admin-Panels von TZRat und ein Admin-Panel von DarkSword, einer von mehreren Gruppen genutzten iOS-Exploit-Kette, wurden Mitte 2026 unter derselben IP-Adresse auf verschiedenen Ports betrieben, doch ESET fand keinen belastbaren Beweis für eine Verbindung. ESET vermutet, dass der Server KI nutzen könnte, um die Schadsoftware durch unbekannte Bildschirme zu führen, hat dafür aber keine Belege.

## Quellen

- ESET, [Silent takeover: New Android malware secretly streams screens](https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/), 1. Dezember 2026.
- The Hacker News, [New TZRat Android Malware Silently Hijacks Phones and Streams Victims' Screens](https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html), 2. Dezember 2026.
