---
title: "Citizen Lab findet einen Zero-Click-Exploit für WeChat unter Android, den Candiru offenbar hergestellt hat; behoben in 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  head: "WeChat für Android: Zero-Click-Exploit, behoben in 8.0.80"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab berichtete am 17. Dezember, dass das Spyware-Unternehmen Candiru offenbar einen Exploit hergestellt hat, der Code in WeChat für Android mit den vollen Rechten der App ausführte. Eine präparierte Profilbild-URL und eine Freundschaftsanfrage lösten zwei Fehler auf den Servern von WeChat und vier in der App aus, einer davon in einer veralteten Kopie der Bibliothek SQLCipher; das Opfer musste WeChat nur öffnen oder wieder zu der App wechseln. Citizen Lab fand die Konsole des Exploits und seine Protokolle auf einem Server, der allem Anschein nach von Candiru betrieben wurde. Die Protokolle zeigten, dass der Exploit auf Nummern in Israel, Finnland, China und Jemen abgefeuert wurde, doch Citizen Lab schätzt, dass der Server wahrscheinlich nicht von einem Kunden von Candiru genutzt wurde und womöglich der Entwicklung, Tests oder Produktvorführungen diente."
  why: "Citizen Lab informierte Tencent am 1. Oktober und vergewisserte sich, dass die Kette bis zum 10. Oktober auf den Servern von WeChat blockiert war. Citizen Lab fand die App auch bei Installation über Google Play angreifbar. Die Korrekturen in der App kamen zuerst in einer erneut veröffentlichten Ausgabe von 8.0.79, dann in 8.0.80 und späteren Versionen. Citizen Lab ruft dazu auf, die neuesten Updates zu installieren; The Hacker News rät zu prüfen, ob 8.0.80 oder neuer installiert ist, denn allein die Angabe 8.0.79 zeigt nicht, welcher Build auf einem Telefon läuft. Die Freundschaftsanfrage zu ignorieren oder abzulehnen schützte nicht."
  disputed: "Tencent sagte laut The Hacker News gegenüber WIRED, die Auswirkungen seien begrenzt gewesen, eine vollständige Korrektur sei umgesetzt und Nutzer müssten nichts tun; Zahlen nannte das Unternehmen nicht. Weder die Protokolle noch der Bericht von Citizen Lab zeigen, dass ein Telefon infiziert wurde, und ob ein Kunde den Exploit je gegen echte Menschen eingesetzt hat, ist nicht bekannt. Integrity Partners, das 2025 die Vermögenswerte von Candiru kaufte, antwortete WIRED nicht."
---

## Hintergrund

WeChat und seine Schwester-App Weixin für Nutzer in Festlandchina sind Messenger-Apps, die auch Anrufe, Zahlungen, Spiele und Mini-Apps Dritter abwickeln; Tencent, ihr Entwickler, gibt mehr als 1,4 Milliarden monatliche Nutzer an. Candiru ist ein Spyware-Unternehmen. Ein Zero-Click-Exploit ist einer, der kein Tippen und keine Antwort seines Ziels braucht.

## Was geschah

Am 17. Dezember 2026 veröffentlichte Citizen Lab an der Universität Toronto einen Bericht namens BADFRIEND. Ende September 2026 hatten seine Forscher, während sie für einen früheren Bericht die Server von Candiru verfolgten, einen Server in Israel gefunden, der eine Seite mit dem Titel „Panel – WeChat Server“ zeigte. Das Panel schien es jedem Besucher zu erlauben, einen Exploit auf jede beliebige WeChat-Nummer abzufeuern; Citizen Lab testete das nicht, aber das Panel legte Protokolle offen, aus denen die verwendeten Fehler weitgehend hervorgingen. Citizen Lab führte dann die gesamte Kette selbst gegen WeChat 8.0.79 von der WeChat-Website und 8.0.77 von Google Play aus und brachte eigenen Code zur Ausführung.

Die Kette hatte sechs Schritte und nutzte zwei Fehler auf den Servern von WeChat und vier in der Android-App:

1. Der Angreifer setzte die URL seines öffentlichen Profilbilds auf Text mit Anführungszeichen, den der Server annahm.
2. Der Angreifer schickte dem Ziel eine Freundschaftsanfrage. Der Server kopierte die rohe URL in die Nachricht, die er verschickte, sodass der Angreifer ein eigenes Feld hinzufügen konnte.
3. Die App des Ziels setzte dieses Feld ohne Maskierung in eine Datenbankabfrage ein, sodass der Angreifer Datenbankbefehle einschleusen konnte.
4. Ein Fehler in der veralteten Kopie der Bibliothek SQLCipher in WeChat, den SQLCipher am 28. April 2026 in Version 4.15.0 behoben hatte (CVE-2026-51936), erlaubte diesen Befehlen, in die Datenbank der App zu schreiben und Dateien zum Herunterladen vom Server des Angreifers einzureihen.
5. Als das Ziel WeChat öffnete oder zurückkehrte, liefen die Downloads; ein Pfadfehler und eine fehlerhafte Integritätsprüfung erlaubten ihnen, Teile von XWeb, der eingebauten Webkomponente von WeChat, zu ersetzen.
6. Beim nächsten Öffnen lud WeChat die Version des Angreifers, deren Code dann mit allen Rechten von WeChat lief.

Laut Citizen Lab war das Einzige, was vom Ziel verlangt wurde, WeChat zu öffnen oder in den Vordergrund zu holen. Das ersetzte XWeb wurde allerdings nur bei einem Konto von selbst geladen, das schon einmal ein WeChat-Mini-Programm geöffnet hatte, ein Merkmal, das die Server von WeChat speichern; bei einem neuen Konto geschah das nicht. The Hacker News merkt an, dass das Ignorieren oder Ablehnen der Freundschaftsanfrage nicht schützte.

Citizen Lab informierte Tencent am 1. Oktober 2026. Korrekturen in der App erschienen zuerst in einem neu veröffentlichten 8.0.79-Build vom 8. Oktober; am 10. Oktober bestätigte Citizen Lab, dass die serverseitigen Probleme entschärft oder behoben waren; und die erste reguläre Version mit den Korrekturen, 8.0.80, erschien am 28. Oktober.

## Wer betroffen ist

Die Kette richtet sich gegen WeChat für Android. Citizen Lab bestätigte sie gegen 8.0.79 von der WeChat-Website und 8.0.77 von Google Play. Die Protokolle des Panels zeigten, dass der Exploit auf Telefonnummern in Israel, Finnland, China und im Jemen abgefeuert wurde. Der Bericht sagt nicht, wie weit die anfälligen Versionen zurückreichen.

## Was man tun kann

Citizen Lab fordert alle Nutzer auf, die neuesten WeChat-Updates zu installieren. The Hacker News weist darauf hin, dass die Versionsnummer 8.0.79 nicht zeigt, ob ein Telefon das Original oder die korrigierte Neuveröffentlichung ausführt, und dass 8.0.80 oder neuer die sicherere Prüfung ist.

## Was umstritten oder unbekannt ist

Citizen Lab schätzt, dass der gefundene Server wahrscheinlich nicht von einem Kunden von Candiru genutzt wurde und möglicherweise der Entwicklung, Tests oder Vorführungen diente; weder seine Protokolle noch der Bericht zeigen, dass ein Telefon infiziert wurde, und ob ein Kunde den Exploit je gegen echte Menschen eingesetzt hat, ist nicht bekannt. Tencent sagte WIRED, wie The Hacker News berichtet, „die Auswirkungen waren begrenzt“, eine vollständige Korrektur sei umgesetzt und Nutzer müssten nichts tun; Zahlen nannte es nicht. Integrity Partners, das 2025 die Vermögenswerte von Candiru kaufte, antwortete WIRED nicht. The Hacker News ergänzt, der Bericht sage nicht, ob die serverseitigen Änderungen allein Telefone mit älteren Builds vollständig schützen.

## Quellen

- Citizen Lab, [BADFRIEND: A Look at Candiru's In-the-Wild Zero-Click Exploit Against Android WeChat Users](https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/) (Bericht 197), 17. Dezember 2026.
- The Hacker News, [Candiru-Linked WeChat Exploit Enabled Zero-Click Code Execution on Android via Friend Requests](https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html), 17. Dezember 2026.
