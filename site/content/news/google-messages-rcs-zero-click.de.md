---
title: "Google Messages konnte über RCS ohne ein Tippen fremden Code ausführen; Google hat den Zugang geschlossen"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "Google Messages: RCS-Lücke ließ Code ohne Tippen laufen"
  source: "Tower of Hanoi"
  link: "https://towerofhanoi.it/writeups/google-messages-rcs-rce/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html"
  what: "Am 21. Dezember veröffentlichte der Sicherheitsforscher Gabriele Digregorio einen Angriff, bei dem Nachrichten über RCS, den Nachfolger der SMS, Code in Google Messages auf einem Android-Telefon ausführten, ohne dass dessen Besitzer etwas antippen oder öffnen musste. Die App speicherte eine eingehende Datei unter dem Namen, den der Absender ihr gab, und prüfte nicht, ob sie damit im Ordner für Anhänge blieb. So konnte der Absender Dateien an anderen Stellen im privaten Speicher der App ablegen, die später die Spam-Prüfung der App selbst lud. Digregorio entwickelte und testete den Angriff auf einem Pixel 9 Pro XL und meldete ihn Google am 2. September 2026."
  why: "Google Messages lädt RCS-Anhänge standardmäßig im Hintergrund herunter, eine Datei kann also ankommen, bevor der Chat geöffnet wird. Nach der Auswertung späterer Builds durch den Forscher hat Google den Zugang geschlossen und die App so geändert, dass sie die beiden Arten von Dateien ablehnt, auf die der Angriff angewiesen war. Die Korrektur kommt mit der App und nicht mit einem Sicherheitsupdate für Android; laut The Hacker News bekommt man sie deshalb nur, wenn man Google Messages über den Play Store aktuell hält."
  disputed: "Keine der beiden Quellen berichtet von einem echten Angriff mit dieser Methode. Der Forscher sagt, dass die letzte Stufe nicht jedes Mal gelingt und dass zwei der zugrunde liegenden Fehler weiter in der App stecken; The Hacker News merkt dazu an, dass sein Angriff sie nur über den inzwischen geschlossenen Zugang erreichte. Welche Version welche Korrektur brachte, hat er selbst rekonstruiert; Google habe ihm weder diese Frage beantwortet noch die, welche CVE-Nummern für die Fehler gelten würden."
---

## Hintergrund

RCS ist ein Nachrichtenstandard, der SMS und MMS ablösen soll, mit Gruppenchats, Lesebestätigungen und dem Versand von Dateien. Google Messages schaltet ihn von selbst ein, wo Telefon und Netz ihn unterstützen. Die App prüft Nachrichten und Nummern außerdem auf dem Telefon auf Spam, mit kleinen Programmen und Modellen, die sie getrennt von der App selbst herunterlädt.

Ein Zero-Click-Angriff ist einer, der kein Tippen und keine Antwort seines Ziels braucht.

## Was geschah

Am 21. Dezember 2026 veröffentlichte Gabriele Digregorio die Einzelheiten auf der Website von Tower of Hanoi. Der Angriff verbindet mehrere Schwachstellen:

1. Der Angreifer schickt über RCS Dateien, deren Namen Pfadzeichen enthalten. Google Messages übernahm den Namen, wie er kam, und schrieb die Dateien außerhalb des Ordners für Anhänge in andere Teile seines privaten Speichers.
2. Zwei der Dateien geben sich als Sicherungskopien von Einstellungen aus, die der App sagen, welche Komponenten der Spam-Prüfung sie laden soll. Wenn Android die App das nächste Mal neu startet, ersetzen die gefälschten Einstellungen die echten.
3. Eine gewöhnliche Textnachricht von einer Nummer, die nicht in den Kontakten steht, startet die Spam-Prüfung, und diese lädt die abgelegten Dateien.
4. Zuerst läuft ein kleines Skript in einem Interpreter, der in die App eingebaut ist. Ein Speicherfehler in dem Code, der die Modelle verarbeitet, lässt dann das eigene Programm des Angreifers in Google Messages laufen.

Die letzte Stufe hängt davon ab, wie der Arbeitsspeicher gerade belegt ist, und kann deshalb scheitern. Die abgelegten Dateien überstehen einen Absturz jedoch, und eine weitere gewöhnliche Nachricht genügt für den nächsten Versuch. Laut dem Bericht wird man sie nur los, indem man die Daten der App löscht.

Aus der App Google Messages selbst lassen sich die präparierten Namen nicht verschicken, denn sie entfernt die Pfadzeichen. Der Forscher sandte die Dateien direkt über die RCS-Dienste von Google, mit einem funktionierenden RCS-Konto.

Er meldete den Angriff am 2. September 2026. Google nahm die Meldung am 23. September an und vergab am 19. November einen Bonus von 5.000 Dollar für die Neuartigkeit. Nach seinen Angaben teilte Google ihm auch mit, dass es den Skript-Interpreter wegen der Meldung entfernt hat.

## Wer betroffen ist

Der vollständige Angriff wurde für eine einzige Kombination entwickelt und an ihr getestet: ein Pixel 9 Pro XL mit Android 17, dem Sicherheitsupdate vom 5. August 2026 und einem Build von Google Messages von Ende August 2026. Den ersten Fehler fand der Forscher beim Lesen des Codes auch in einem Build von Google Messages für Uhren mit Wear OS, den Rest probierte er dort nicht aus. Der Angriff endet im Prozess von Google Messages; der Bericht zeigt keinen Schritt darüber hinaus.

## Was man tun kann

Google Messages über den Play Store aktuell halten. The Hacker News sagt, dass Telefone mit eingeschalteten automatischen Updates die Korrekturen bereits haben und dass ein Sicherheitsupdate für Android sie nicht mitbringt.

Nach Darstellung des Forschers kam die Prüfung der Dateinamen zunächst hinter einem Schalter, den Google von seinen Servern aus steuert, und wurde später dauerhaft. Für die korrigierten Builds nennt er nur interne Versionscodes: 328483063 für die dauerhafte Prüfung und 329290063 für den Build, der die beiden Arten von Dateien ablehnt.

## Was umstritten oder unbekannt ist

Keine der beiden Quellen berichtet von einem Angriff auf echte Menschen. Der Forscher verglich 47 öffentliche Builds mithilfe eines KI-Modells und nennt die so gewonnene Zeitleiste eine Rekonstruktion nach bestem Bemühen; auf seine Frage, welche Versionen die Korrekturen enthielten, habe Google nicht geantwortet. Er sagt auch, dass ein zweiter Pfadfehler und der Speicherfehler weiter in der App stecken. The Hacker News ergänzt, dass der Angriff beide nur über den ersten Fehler erreichte, und der ist behoben.

Laut The Hacker News wurde keine CVE-Nummer vergeben. Seinen Angriffscode hält der Forscher vorerst zurück, er will ihn in den kommenden Wochen veröffentlichen. Keine der beiden Quellen enthält eine Stellungnahme von Google.

## Quellen

- Tower of Hanoi, [From RCS Path Traversal to Zero-Click RCE in Google Messages](https://towerofhanoi.it/writeups/google-messages-rcs-rce/), von Gabriele Digregorio, 21. Dezember 2026.
- The Hacker News, [Researcher Chains RCS Attachment Flaw to Zero-Click Code Execution in Google Messages](https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html), 21. Dezember 2026.
