---
title: "Google entfernt Apps mit einem datensammelnden SDK, das auf geschätzt 60 Millionen Geräten lief"
date: 2022-04-06
categories: ["data"]
params:
  head: "Measurement Systems: Google entfernt Apps mit diesem SDK"
  source: "SiliconANGLE (on the AppCensus findings)"
  link: "https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/"
  source2: "Bitdefender"
  link2: "https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies"
  what: "Forscher von AppCensus fanden in Apps bei Google Play ein SDK der panamaischen Firma Measurement Systems, das Telefonnummern, E-Mail-Adressen und GPS-Daten abgriff und die Zwischenablage lesen konnte. Apps damit liefen Schätzungen zufolge auf mindestens 60 Millionen Geräten. Google entfernte im März 2022 Dutzende davon."
  why: "Gewöhnliche Apps, darunter Gebets- und Blitzer-Apps, enthielten diesen Code, und sein Hersteller bezahlte Entwickler dafür, ihn einzubauen."
  disputed: "Berichte brachten die Firma über Unternehmensunterlagen und Web-Registrierungen mit einem US-Auftragnehmer im Verteidigungsbereich in Verbindung. Measurement Systems nannte das falsch und bestritt jede solche Verbindung."
---

## Hintergrund

Viele Apps enthalten Software Development Kits (SDKs), Code anderer Unternehmen, der Funktionen hinzufügt oder Geld einbringt. Manche SDK-Hersteller bezahlen App-Entwickler dafür, ihren Code einzubauen, und erfassen dann Daten der Nutzer der Apps. Die Nutzer können meist nicht sehen, welche SDKs eine App enthält.

## Was geschah

Serge Egelman vom International Computer Science Institute und der University of California, Berkeley, und Joel Reardon von der University of Calgary, die das App-Analyseunternehmen AppCensus betreiben, fanden in Android-Apps bei Google Play ein SDK, das Daten der Nutzer für Measurement Systems S. de R.L. erfasste, ein Unternehmen mit Sitz in Panama. Sie informierten Google, US-Datenschutzbehörden und das Wall Street Journal, das am 6. April 2022 über die Befunde berichtete.

Laut der Zusammenfassung der Berichte durch SiliconANGLE erfasste das SDK Telefonnummern, E-Mail-Adressen, GPS-Standort und Telefonkennungen. Es konnte außerdem den Inhalt der Zwischenablage, etwa Passwörter, beim Kopieren und Einfügen erfassen und Teile des Telefonspeichers durchsuchen, darunter Dateien im Download-Ordner von WhatsApp. Bitdefender nennt unter Berufung auf AppCensus zusätzlich IMEI-Nummern und die Namen von WLANs und weist darauf hin, dass verschiedene Apps verschiedene Implementierungen des SDK enthielten, die Daten also von App zu App variierten. Das Journal berichtete, dass Measurement Systems Entwickler in aller Welt dafür bezahlte, das SDK einzubauen, und ihnen sagte, es wolle besonders Daten aus dem Nahen Osten, Mittel- und Osteuropa und Asien.

Reardon schrieb, eine Datenbank, die echte E-Mail-Adressen und Telefonnummern von Menschen mit ihrem genauen Standortverlauf verknüpft, könne dazu genutzt werden, die Bewegungen einer Person anhand ihrer Telefonnummer oder E-Mail-Adresse nachzuschlagen und Journalisten, Dissidenten oder politische Gegner ins Visier zu nehmen.

Nach dem Bericht der Forscher entfernte Google die Apps mit dem SDK am 25. März 2022 aus Google Play. Ein Sprecher von Google sagte, sie könnten zurückkehren, wenn das SDK entfernt werde.

## Wer betroffen ist

Nutzer der Android-Apps, die das SDK enthielten. Darunter waren mehrere muslimische Gebets-Apps mit mehr als 10 Millionen Downloads, eine App, die Blitzer auf Autobahnen erkennt, und weitere beliebte Apps; Bitdefender schreibt, die Forscher hätten 11 Apps identifiziert, während SiliconANGLE berichtet, Google habe Dutzende entfernt. Apps mit dem SDK waren Schätzungen zufolge auf mindestens 60 Millionen Android-Geräten installiert.

## Was man tun kann

Die Quellen nennen keine konkreten Schritte. Bitdefender weist darauf hin, dass die Entfernung der Apps aus dem Store von Google die Erfassung auf Telefonen, auf denen sie noch installiert sind, nicht stoppt.

## Was umstritten oder unbekannt ist

Die Berichte verbanden Measurement Systems über Firmenunterlagen und Web-Registrierungen mit einem Rüstungsauftragnehmer in Virginia, der für US-Behörden der nationalen Sicherheit in den Bereichen Cyber-Aufklärung, Netzverteidigung und nachrichtendienstliche Überwachung arbeitet. AppCensus stellte fest, dass die Domain des Unternehmens von VOSTROM Holdings registriert worden war, einem Unternehmen in Virginia, das auch Packet Forensics registriert hatte, wie Bitdefender zitiert. Measurement Systems erklärte, die Vorwürfe seien falsch und es habe keine Verbindungen zu US-Rüstungsauftragnehmern. Das US-Verteidigungsministerium erklärte auf den Bericht hin, es kaufe öffentlich und kommerziell verfügbare Daten, um seine Analyse ausländischer Bedrohungen zu stützen. Wer die erfassten Daten erhielt, ist in den Quellen nicht belegt.

## Quellen

- SiliconANGLE, [Google removes Android apps with spyware linked to US security agencies](https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/), 6. April 2022.
- Bitdefender, [Google Removes Spying Apps from Store; Data Possibly Collected by US Agencies](https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies), 8. April 2022.
