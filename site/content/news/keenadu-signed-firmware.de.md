---
title: "Keenadu-Hintertür in gültig signierter Firmware von Android-Tablets gefunden"
date: 2026-02-17
categories: ["malware"]
params:
  head: "Keenadu: Hintertür in signierter Android-Tablet-Firmware"
  source: "Kaspersky Securelist"
  link: "https://securelist.com/keenadu-android-backdoor/118913/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/"
  what: "Kaspersky fand eine Hintertür, die in die Firmware von Alldocube- und weiteren, nicht genannten Tablets eingebaut war, in Images mit gültigen Signaturen und in einigen Over-the-Air-Updates. Die Hintertür ermöglicht Fernsteuerung und dient vor allem dem Werbebetrug. Kaspersky zählte 13.715 Nutzer, die mit ihr oder ihren Modulen in Kontakt kamen."
  why: "Eine gültige Signatur bedeutete nicht, dass die Firmware sauber war: Die Forscher nehmen an, dass der Code beim Erstellen der Firmware hinzugefügt wurde."
  disputed: "Alldocube räumte früher Schadsoftware in einem Modell ein und veröffentlichte später Firmware, die Kaspersky als sauber befand. Laut Google wurden die betroffenen Play-Apps entfernt, und Play Protect blockiert bekannte Versionen."
---

## Hintergrund

Android-Firmware, die Software, mit der ein Gerät ausgeliefert wird, wird von ihrem Hersteller signiert, damit das Gerät nur echte Updates annimmt. Im April 2025 hatte Kaspersky über eine Version der Backdoor Triada berichtet, die in der Firmware gefälschter Android-Geräte versteckt war. Auf der Suche nach ähnlichen Bedrohungen fanden seine Forscher eine neue, die sie Keenadu nannten.

## Was geschah

Am 17. Februar 2026 veröffentlichte Securelist von Kaspersky seine Analyse. Keenadu sitzt in libandroid_runtime.so, einer Kernbibliothek von Android, und lädt von dort eine Kopie von sich in jede App, die auf dem Gerät startet. Es ist ein mehrstufiger Loader, der seinen Betreibern uneingeschränkte Fernsteuerung gibt. In mehreren Fällen kam die infizierte Firmware als Over-the-Air-Update (OTA).

Kaspersky bestätigte die Backdoor in öffentlicher Firmware von Alldocube-Tablets, nachdem Nutzer verdächtige Netzwerkabfragen gemeldet hatten. Beim iPlay 50 mini Pro waren die Firmware vom 18. August 2023 und jede spätere geprüfte Version infiziert, auch solche, die nach einer öffentlichen Erklärung von Alldocube zu Schadsoftware in einem Modell erschienen. Alle Abbilder trugen gültige digitale Signaturen. Kaspersky argumentiert, dass die Kompromittierung eines Update-Servers nicht gereicht hätte, da ein Angreifer auch die privaten Signaturschlüssel gebraucht hätte; es folgert, dass der Code höchstwahrscheinlich beim Erstellen der Firmware hinzugefügt wurde, über eine bösartige Bibliothek, die unter einem Namen, der wie eine MediaTek-Komponente aussehen sollte, in den Quellcode der Firmware gelegt wurde. Es spricht von einem Angriff auf die Lieferkette und sagt, die Hersteller hätten es möglicherweise nicht gewusst.

Die von Kaspersky beschafften Nutzlasten kapern die Suchmaschine im Browser und schicken die in die Adressleiste von Chrome eingegebenen Suchanfragen an die Angreifer, verdienen Geld mit App-Installationen und klicken heimlich auf Anzeigen. Keenadu wurde auch in System-Apps einiger Geräte eingebaut gefunden, darunter ein Gesichtserkennungsdienst und ein Launcher; in anderen Apps; und als Klickmodul in Smart-Kamera-Apps bei Google Play, die mehr als 300.000 Mal heruntergeladen worden waren. Kaspersky fand eine Verbindung zwischen Keenadu und dem Botnetz BADBOX, das den Keenadu-Loader herunterlud, hält beide aber für getrennte Botnetze. Es bestätigte auch Verbindungen zwischen BADBOX, Triada und Vo1d, sagt aber, dass diese Verbindungen für sich genommen nicht zeigen, dass Keenadu und Triada direkt miteinander verbunden sind.

## Wer betroffen ist

Besitzer von Tablets mit infizierter Firmware: Kaspersky fand die Backdoor in Geräten von Alldocube und nach seinen Daten in Tablets anderer Hersteller, die es benachrichtigt hat, aber nicht nennt. Es zählte weltweit 13.715 Nutzer, die auf Keenadu oder seine Module gestoßen waren, die meisten in Russland, Japan, Deutschland, Brasilien und den Niederlanden. Nutzer haben sich über aufdringliche Werbung und unerklärliche Geräusche auf infizierten Tablets beklagt.

## Was man tun kann

Laut Kaspersky lässt sich die infizierte Bibliothek mit den normalen Werkzeugen von Android nicht entfernen, ohne dass das Gerät nicht mehr startet. Es rät, nach einem Firmware-Update zu suchen, da es bereits eine saubere Version geben kann, und das Gerät dann mit einem zuverlässigen Sicherheitsprodukt zu prüfen; selbst eine saubere Firmware zu installieren, wenn der Hersteller keine anbietet, im Wissen, dass dies das Gerät unbrauchbar machen kann; und das Gerät nicht zu benutzen, bis die Firmware ersetzt ist. Ist eine System-App infiziert, empfiehlt es, auf eine andere App auszuweichen oder diese Funktion zu meiden. Eine infizierte App, die der Nutzer selbst installiert hat, lässt sich einfach deinstallieren.

## Was umstritten oder unbekannt ist

Alldocube hatte zuvor Schadsoftware in einem seiner Tablet-Modelle eingeräumt, ohne zu sagen, welche oder wie. Später gab es neue Firmware heraus und bat Kaspersky, sie zu prüfen, und Kaspersky bestätigte, dass diese Versionen nicht infiziert waren. Kaspersky wies Google auf die infizierten Play-Apps hin, und Google entfernte die Schadsoftware. Kaspersky sagt, Keenadu werde derzeit hauptsächlich für Werbebetrug genutzt, schließt aber nicht aus, dass es später zum Diebstahl von Zugangsdaten eingesetzt wird. Die Namen der anderen betroffenen Hersteller sind nicht bekannt.

## Quellen

- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17. Februar 2026.
- BleepingComputer, [Bericht über die Backdoor Keenadu in Android-Firmware und Apps bei Google Play](https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/), Februar 2026.
