---
title: "Kostenlose Android-VPN-Apps: 29 von 281 hatten Lecks"
date: 2026-12-28
categories: ["vpns", "data"]
params:
  source: "Vortrag auf dem 40C3 (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps"
  source2: "Wang et al. (NDSS 2026)"
  link2: "https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf"
  what: "Von 281 beliebten kostenlosen VPN-Apps aus Google Play ließen 29 Datenverkehr nach außen, den sie hätten schützen sollen, wie Forscher von drei Hochschulen feststellten. Vier davon nutzten einen Tunnel ganz ohne Verschlüsselung. Fünf Apps holten ihre VPN-Einstellungen unverschlüsselt ab; damit kann jemand im selben Netzwerk die Verbindung auf einen eigenen Server lenken. Die Studie erschien im Februar 2026 und wurde am 28. Dezember auf dem Kongress 40C3 erneut vorgestellt. Die Apps stammen aus Suchergebnissen von Google Play vom November 2024 und wurden vor Erscheinen des Papers getestet, sie können sich seither also geändert haben."
  why: "Eine VPN-App verarbeitet den gesamten Internetverkehr eines Telefons. Wer eine nutzt, verlagert das Vertrauen vom Internetanbieter auf den Hersteller der App. Die schwersten dieser Fehler sind in der App nicht zu sehen, merkt The Hacker News an. Auch ein Abzeichen klärt das nicht: Elf der untersuchten Apps hatten laut der Beschreibung des Vortrags das Abzeichen von Google Play für eine unabhängige Sicherheitsprüfung."
  disputed: "Google sagte The Hacker News im Juli, es schreite ein, wenn es feststelle, dass eine App gegen seine Regeln verstoßen hat. Ob es die in jenem Bericht genannten Apps überprüfen werde, sagte es nicht. Zwei der fünf Apps mit unverschlüsselten Einstellungen übertrugen sie zu diesem Zeitpunkt nicht mehr so, wie ein neuer Test der Forscher zeigte. Wie sich die Apps heute verhalten, ist nicht bekannt."
---

## Hintergrund

Ein VPN schickt den Datenverkehr eines Telefons durch einen verschlüsselten Tunnel zum Server des Anbieters, sodass der Internetanbieter oder der Betreiber eines WLANs ihn nicht lesen kann. An deren Stelle steht dann der VPN-Anbieter.

Forscher der University of Michigan, der University of New Mexico und des IIT Delhi bauten ein System namens MVPNalyzer, um zu prüfen, wie gut Android-VPN-Apps das tun. Sie testeten Apps, die ohne Konto und ohne Zahlung funktionieren, auf Telefonen mit Android 14.

## Was geschah

**Lecks.** 24 Apps ließen DNS-Anfragen aus dem Tunnel. Diese zeigen, welche Websites jemand besucht. Sechs ließen Datenverkehr des Browsers nach außen, und vier hatten Tunnel ohne Verschlüsselung. Einige Apps gehören zu mehr als einer dieser Gruppen; zusammen sind es 29.

**Unverschlüsselte Daten.** 61 Apps schickten einen Teil der Daten unverschlüsselt außerhalb des Tunnels. Bei fünf von ihnen gehörte die Datei mit den VPN-Einstellungen dazu. Jemand im selben Netzwerk könnte sie austauschen und das Telefon auf einen eigenen Server führen. Dass das funktioniert, bestätigten die Forscher auf ihren eigenen Telefonen.

**Leicht zu erkennen.** 143 Apps ließen sich mit einfachen Mitteln als VPN erkennen, etwa an den Ports, die sie nutzen. Etwa zwei Drittel davon geben offen oder sinngemäß an, Sperren zu umgehen.

**Tracking.** 76 Apps schickten die Werbe-ID des Telefons. 246 Apps, mehr als 80 Prozent, kontaktierten Adressen, die auf Listen von Werbe- und Trackingdiensten stehen.

**Die fünf Apps.** The Hacker News nannte sie im Juli, mit ihren Paketnamen, da mehrere so heißen wie andere Apps. Im neuen Test der Forscher zu dieser Zeit galt:

- VPN Pro (com.nebulatech.voocvpnpro) und Hexa VPN (com.secure.vpn.proxy) übertrugen die Datei nicht mehr unverschlüsselt.
- BambooVPN: Turbo Fast VPN (free.vpn.unblock.proxy.bamboovpn), Free VPN (com.appoxide.freevpn) und 101 VPN (com.shwe.vpn101) taten es noch.

BambooVPN und VPN Pro hatten den Forschern geantwortet und versprochen, auf HTTPS umzustellen. Die anderen drei hatten nicht geantwortet. All das ist der Stand vom Juli 2026, nicht der von heute.

## Wer betroffen ist

Menschen, die eine der Apps nutzen, bei denen die Studie ein Problem fand. Nach der Zählung des Papers wurden diese Apps mehr als 2,2 Milliarden Mal installiert; auf die 24 mit DNS-Lecks entfallen 360 Millionen Installationen. Die Studie erfasst nur kostenlose Android-Apps und sagt nichts über iPhone-Apps.

## Was man tun kann

- Die App in der Tabelle auf der letzten Seite des [Papers](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf) nachschlagen. Sie nennt die Apps nach Art des Problems und fügt den Paketnamen hinzu, wo mehrere gleich heißen. Sie zeigt, was damals gefunden wurde, nicht, wie eine App heute ist. Vier der fünf Apps oben stehen dort nicht unter den Namen, die The Hacker News angibt; ein fehlender Name entlastet eine App also nicht.
- Einen Anbieter vorziehen, der eine aktuelle unabhängige Sicherheitsprüfung veröffentlicht hat, rät The Hacker News, und bei kostenlosen Apps voller Werbung vorsichtig sein.
- Ein „Verified“-Abzeichen oder das Versprechen, keine Protokolle zu führen, als Ausgangspunkt nehmen, nicht als Beweis.

## Was umstritten oder unbekannt ist

Die Zahlen unterscheiden sich stellenweise. The Hacker News schreibt von 169 leicht erkennbaren Apps und von 2,4 Milliarden Installationen; im Paper sind es 143 und 2,2 Milliarden, und dieser Beitrag folgt dem Paper.

Google sagte The Hacker News, das Abzeichen bedeute, dass eine App eine Sicherheitsprüfung durch ein Labor der App Defense Alliance bestanden hat. Die Beschreibung des Vortrags sagt nicht, welche elf Apps das Abzeichen hatten und welche Probleme bei ihnen gefunden wurden.

Laut dem Paper informierten die Forscher die Anbieter über die ausnutzbaren Fehler, aber nicht über das Tracking oder darüber, wie leicht eine App zu erkennen ist. Was sich seit dem neuen Test im Juli geändert hat, ist nicht bekannt.

## Quellen

- Aaron Ortwein, [Can You Trust Your VPN? An Audit of 281 Android VPN Apps](https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps), Vortrag auf dem 40C3, 28. Dezember 2026.
- Wayne Wang, Aaron Ortwein, Enrique Sobrados und andere, [MVPNalyzer: An Investigative Framework for Auditing the Security & Privacy of Mobile VPNs](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf), NDSS Symposium, Februar 2026.
- The Hacker News, [Study of 281 Free Android VPN Apps Finds Traffic Leaks, Unencrypted Data, and Tracking](https://thehackernews.com/2026/07/study-of-281-free-android-vpn-apps.html), 10. Juli 2026, aktualisiert am 12. Juli 2026.
