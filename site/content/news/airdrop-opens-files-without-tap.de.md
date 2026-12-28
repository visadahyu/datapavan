---
title: "iPhone: AirDrop-Lücke konnte Dateien ohne Antippen öffnen"
date: 2026-12-24
categories: ["flaws"]
params:
  source: "Calif"
  link: "https://calif.io/research/airdrop"
  source2: "Apple"
  link2: "https://support.apple.com/en-us/150281"
  what: "Durch eine Lücke, die Apple am 21. Dezember behoben hat, konnte sich jemand in der Nähe über AirDrop als Besitzer eines iPhones ausgeben, sodass das Telefon eine Datei annahm und ohne Antippen öffnete, wie die Sicherheitsfirma Calif am 24. Dezember berichtete. In ihrem Test gelang das auch, wenn AirDrop nur von Kontakten empfangen sollte. Calif sagt, es habe das Testtelefon danach mit drei weiteren eigenen Exploits übernommen, die es nicht veröffentlicht hat. Behoben ist die Lücke in iOS 27.3.1 und, für iPhone XS, XS Max und XR, in iOS 18.7.13. Apples eigener Hinweis beschreibt sie (CVE-2026-114015) nur als Risiko, dass Netzwerkverkehr abgefangen wird."
  why: "Eine schädliche Datei muss meist erst von einem Menschen geöffnet werden. Hier tat das laut Calif das Telefon von selbst, und die Einstellung, nur von Kontakten zu empfangen (Contacts Only), verhinderte es nicht. Das Update schließt diese Lücke, aber nicht alles, was Calif beschreibt: Wer bereits in ein Gerät eines Apple Accounts eingedrungen ist, kann dessen AirDrop-Schlüssel kopieren und Dateien an die anderen Geräte des Accounts senden, selbst wenn diese auf dem neuesten Stand sind."
  disputed: "Dass die Lücke bis zu AirDrop reicht, ist ein Befund von Calif, gezeigt an eigenen Telefonen. The Hacker News fand keine unabhängige Bestätigung, keine öffentliche Antwort von Apple auf die AirDrop-Befunde und keinen Bericht über Angriffe mit dieser Methode. Die Übernahme des ganzen Telefons stützt sich auf Califs Darstellung und Video: Die veröffentlichten Protokolle enden dort, wo sich die Datei öffnet."
---

## Hintergrund

AirDrop überträgt Dateien zwischen Apple-Geräten, die nahe beieinander sind. Eine Datei von einer anderen Person wartet, bis man auf „Annehmen“ tippt. Dateien zwischen Geräten, die beim selben Apple Account angemeldet sind, werden laut Apples Anleitung automatisch angenommen. Calif ergänzt, dass eine solche Datei auch geöffnet wird, und zwar in der App, die für ihren Typ zuständig ist.

Damit klar ist, wer sendet, zeigen sich die beiden Geräte gegenseitig Zertifikate, eine Art digitalen Ausweis. Der Fehler lag darin, wie Apples Software sie prüfte.

## Was geschah

**Die Zertifikatslücke.** Am 21. Dezember veröffentlichte Apple iOS 27.3.1 und schrieb, ein Angreifer in einer privilegierten Netzwerkposition könne womöglich Datenverkehr abfangen. Calif untersuchte die Korrektur und stellte fest, dass derselbe Fehler auch AirDrop betraf: Ein Laptop konnte sich als Besitzer des Telefons ausgeben, ohne einen von dessen Schlüsseln zu haben. In Califs Video nimmt ein iPhone 18 Pro mit iOS 27.3 ein PDF an und öffnet es, ohne dass jemand es berührt. Ein iPhone 15 Pro mit iOS 27.2.1 tat dasselbe. Ein Telefon mit 27.3.1 wies die gefälschte Identität ab.

**Ein gestohlener Schlüssel.** Der zweite Weg braucht die Lücke nicht, und das Update schließt ihn nicht. Wer bereits ein Gerät kontrolliert, kann den Schlüssel kopieren, den es für AirDrop verwendet, und danach als echtes Gerät desselben Accounts auftreten. In Califs Test nahm ein Telefon mit iOS 27.3.1 ein so gesendetes PDF an und öffnete es.

**Ein weiterer Fehler.** Calif erwähnt außerdem einen anderen Fehler, der nichts mit der Zertifikatsprüfung zu tun hat, den eine fremde Person im Vorbeigehen nutzen könnte und der unter iOS 27.3.1 noch funktioniert. Calif sagt, es melde ihn gerade an Apple, und nennt keine Einzelheiten, bis er behoben ist.

## Wer betroffen ist

Nach Califs Darstellung iPhones mit iOS 27.3 und älter, auf denen AirDrop eingeschaltet ist. Gezeigt hat es die Lücke an zwei iPhones, mit 27.3 und 27.2.1. Der Angreifer muss in der Nähe sein und braucht zwei Datensätze aus dem Apple Account der Besitzerin oder des Besitzers. Laut Calif sind sie nicht geheim: Ein iPhone zeigt sie den Personen, die in seinen Kontakten gespeichert sind.

Apple bietet iOS 27.3.1 für das iPhone 11 und neuer an und iOS 18.7.13 für iPhone XS, XS Max und XR. The Hacker News führt die Zertifikatskorrektur auch für iPads, Macs und andere Apple-Geräte auf, die AirDrop-Tests betrafen aber nur iPhones.

Die Entwickler von BoringSSL, der quelloffenen Bibliothek, auf der Apples Komponente aufbaut, sagen, dass nur Apples Einbindung betroffen ist und dass andere, die die Bibliothek nutzen, nichts tun müssen.

## Was man tun kann

- Das Update auf jedem Gerät installieren, das beim selben Apple Account angemeldet ist, nicht nur auf dem Telefon. Laut Calif gefährdet ein schwaches Gerät die anderen.
- Auf einem Gerät, das sich nicht aktualisieren lässt, den Empfang über AirDrop ausschalten (Receiving Off). Laut Calif hilft das auch, wenn ein Schlüssel schon früher gestohlen wurde.
- Eine unerwartete AirDrop-Anfrage ablehnen, auch wenn der Name vertraut wirkt.
- Mit dem Blockierungsmodus, einer iPhone-Einstellung für zusätzlichen Schutz, fragte das Telefon in Califs Test erst nach. Die Anfrage konnte trotzdem so aussehen, als käme sie vom eigenen Gerät oder von einem Kontakt.

## Was umstritten oder unbekannt ist

Apples Hinweis erwähnt AirDrop nicht. Calif hält die drei Exploits zurück, die auf das Öffnen der Datei folgten; andere können diesen Teil also noch nicht prüfen.

Was der weitere Fehler ermöglicht, ist nicht klar. Calif nennt ihn unter den Wegen, an die beiden Datensätze zu kommen; The Hacker News versteht ihn als Weg, eine Datei ohne Antippen zuzustellen.

## Quellen

- Calif, [AirDrop Me If You Can](https://calif.io/research/airdrop), von Stefan Esser, 24. Dezember 2026.
- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21. Dezember 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21. Dezember 2026.
- The Hacker News, [iOS Certificate Flaw Could Let Nearby Attackers Force iPhones to Open AirDrop PDFs Without a Tap](https://thehackernews.com/2026/12/researchers-exploit-ios-certificate.html), 25. Dezember 2026.
- BoringSSL, [Apple Advisory: December 21, 2026 (BoringSSL Not Affected)](https://boringssl.googlesource.com/boringssl/+/refs/heads/main/docs/advisories/2026-12-21.md), 21. Dezember 2026.
- Apple, [Use AirDrop to send items to nearby Apple devices](https://support.apple.com/en-in/guide/iphone/-iphcd8b9f0af/ios), gelesen am 28. Dezember 2026.
