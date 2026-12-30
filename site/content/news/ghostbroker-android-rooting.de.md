---
title: "GhostBroker, Android-Malware von einer falschen Anlageplattform, kann das Telefon ohne Nachfrage rooten"
date: 2026-12-17
categories: ["malware", "flaws"]
params:
  head: "GhostBroker: Android-Malware kann das Telefon rooten"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html"
  what: "ESET berichtete am 17. Dezember, dass AuroraEx, eine nach Einschätzung von ESET betrügerische Online-Anlageplattform, eine Android-App namens GhostBroker verteilt, die nach dem Öffnen sofort versucht, die volle Kontrolle über das Telefon zu übernehmen. Die App bringt 133 Angriffsprofile für verschiedene Telefone und Systemversionen mit und nutzt zwei bekannte Lücken im Kern von Android, dem Linux-Kernel. Wo ein Angriff gelingt, schaltet sie die nötigen Zugriffe ohne Nachfrage ein, überträgt den Bildschirm an ihre Betreiber und lässt sie tippen und Text eingeben. Dieselbe Website bietet iPhone-Malware an, DarkSwordBroker, getarnt als kostenloses VPN namens AuraTunnel, die es auf Daten von Krypto-Wallets und den Passwortspeicher des iPhones abgesehen hat."
  why: "Auf einem Telefon, bei dem der Angriff gelingt, erscheinen die üblichen Zustimmungsabfragen von Android nicht: Ist die App geöffnet, sieht die Person nur eine Anlage-Website. Beide Lücken sind auf Android-Telefonen mit dem Stand der Sicherheitsupdates vom 5. November 2026 oder später behoben. Laut ESET war GhostBroker nie bei Google Play, und Play Protect, auf Telefonen mit Google-Play-Diensten standardmäßig aktiv, stoppt die ihm bekannten Versionen."
  disputed: "ESET konnte nicht feststellen, wie viele Menschen betroffen waren und wo; aus den wenigen Funden und der Anmeldung nur auf Einladung schließt es, dass die Kampagne eher gezielt sein könnte. The Hacker News schreibt, es sei unklar, ob ein Telefon tatsächlich erfolgreich übernommen wurde. Den iPhone-Angriff hat ESET nicht auf iOS-Versionen mit und ohne Korrektur getestet. Keine der beiden Quellen enthält eine Antwort von AuroraEx."
---

## Hintergrund

Android hält jede App in einem eigenen abgeschlossenen Bereich, getrennt von den Daten anderer Apps. Ein Telefon zu rooten heißt, Administratorrechte über das ganze System zu erlangen, und damit fällt diese Schranke.

Bei der Betrugsmasche, die als „Pig Butchering“ bekannt ist, werden Menschen dazu überredet, Geld in eine falsche Anlageplattform zu stecken, bekommen erfundene Gewinne gezeigt und stellen dann fest, dass sie nichts abheben können. ESET glaubt, dass AuroraEx dazugehört. Die Plattform läuft mindestens seit Mai 2025, und im Oktober 2025 kam die Broker-Prüfseite BrokersView zu dem Schluss, dass sie offenbar ein Betrug ist.

## Was geschah

Im Oktober 2026 erzählten die Betreiber der Plattform ihren Nutzern laut ESET, Hacker hätten sie angegriffen, setzten Auszahlungen aus und kündigten als Abhilfe eine mobile App an. Am 29. Oktober boten sie die App auf der eigenen Website an, und am Tag darauf hieß es, die Webversion werde geschlossen. ESET hält diese Geschichten höchstwahrscheinlich für Vorwände, um Menschen zur Installation der Malware zu bewegen. Es entdeckte die Android-App am 2. November und veröffentlichte seine Analyse am 17. Dezember 2026.

GhostBroker zeigt die Anlage-Website an, während es im Hintergrund das Telefon angreift. Es nutzt zwei Lücken, bekannt als GhostLock (CVE-2026-43499) und Dirty Frag (CVE-2026-43284). Erlangt es Root-Rechte, dann:

- schaltet es seine eigene Bedienungshilfe ein, die den Bildschirm lesen und Text eingeben kann;
- macht es sich zum Geräteadministrator, was die Deinstallation erschwert;
- erlaubt es sich selbst, den Bildschirm aufzunehmen, und überträgt ihn mit scrcpy, einem legitimen Werkzeug zum Spiegeln des Bildschirms, ohne die übliche Zustimmungsabfrage oder Anzeige;
- nimmt es über eine veränderte Kopie des Open-Source-Projekts vitRemote Tippen, Wischen und Text von seinen Betreibern entgegen.

ESET warnt, dass die Betreiber auf diese Weise an Passwörter, PINs und Einmalcodes gelangen und Geld aus Banking- und Wallet-Apps abziehen könnten. Die Root-Rechte gehen beim Neustart des Telefons verloren, doch solange die App installiert bleibt, kann sie erneut angreifen. Auch wenn man das Beenden der App erzwingt, endet die Übertragung nicht unbedingt.

Die iPhone-App funktioniert als VPN, versucht aber auch, den Schlüsselbund auszulesen, in dem iOS gespeicherte Passwörter aufbewahrt, dazu Apples Notizen-App und die Daten von mehr als 150 Krypto-Wallet-Apps.

## Wer betroffen ist

Die Profile von GhostBroker decken Modelle von Samsung, Google, vivo und iQOO, OPPO, Xiaomi, Redmi und OnePlus ab, darunter aktuelle Spitzenmodelle. Ob der Angriff gelingt, hängt vom Modell, von der Firmware, von der Kernel-Version und davon ab, ob die Lücken geschlossen sind. Die iPhone-Malware ist so geschrieben, dass sie ihre eigentliche Datensammlung überspringt: bei Version 17 ab iOS 17.8, bei Version 18 ab 18.7.2 und bei Version 26 ab 26.6.2. Chinesischsprachige Elemente deuten für ESET darauf hin, dass Chinesischsprachige zu den Hauptzielen gehören könnten.

## Was man tun kann

ESET rät zu Vorsicht bei Anlageangeboten, dazu, keine Apps aus nicht vertrauenswürdigen Quellen zu installieren, und dazu, die neuesten Sicherheitsupdates einzuspielen. Unter Android sollte man prüfen, ob für das Telefon der Stand vom 5. November 2026 oder ein späterer verfügbar ist.

Zum Entfernen von GhostBroker nennt ESET diese Reihenfolge:

1. In den Sicherheitseinstellungen des Telefons die Liste der Apps mit Geräteadministrator-Rechten suchen und AURORAEX deaktivieren.
2. In den Einstellungen der Bedienungshilfen den Dienst namens vitRemote remote control ausschalten.
3. Die App deinstallieren und das Telefon neu starten.

Auf einem iPhone die App AuraTunnel löschen, ein eventuell mit ihr installiertes Entwicklerprofil entfernen und iOS aktualisieren.

Das Entfernen macht einen Diebstahl nicht rückgängig. ESET empfiehlt, Passwörter von einem vertrauenswürdigen Gerät aus zu ändern, die Anmeldung in zwei Schritten zu nutzen, Konten auf fremde Buchungen zu prüfen und Kryptowährung in eine neu angelegte Wallet zu übertragen.

## Was umstritten oder unbekannt ist

Die Zahl der Opfer und ihre Länder sind nicht bekannt. Den Beginn der Verbreitung von GhostBroker datiert ESET mit mittlerer Sicherheit auf Ende Oktober 2026. Es vermutet, dass iPhone-Nutzer vom Kundendienst der Plattform durch die Installation geführt wurden, da die Website keine Anleitung gibt. Der Angriffscode stammt offenbar aus öffentlichen Projekten; ESET hat keine Hinweise darauf, dass deren Entwickler beteiligt sind.

## Quellen

- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17. Dezember 2026.
- The Hacker News, [Investment Scam Spreads Android Rooting and iOS Malware Targeting 150+ Crypto Wallet Apps](https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html), 21. Dezember 2026.
