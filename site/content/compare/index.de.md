---
title: "Welches Datenschutz-Tool für Android kann was?"
description: "Datapavan, TrackerControl, PCAPdroid, εxodus, NetGuard und RethinkDNS im Vergleich: was jedes zeigt, blockiert und kostet und wann ein anderes besser passt."
wide: true
---

Sechs Open-Source-Tools zeigen, was die Apps auf einem Android-Telefon tun, und jedes übernimmt einen anderen Teil
davon. Diese Seite stellt sie nebeneinander. **Eines davon, Datapavan, entwickeln wir selbst; behalten Sie das beim
Lesen im Kopf.** Was hier über die anderen steht, stammt von den eigenen Seiten ihrer Hersteller und aus ihrem
veröffentlichten Code, am 23. Dezember 2026 zweimal gelesen, und ist unten verlinkt. Wenn eine Zeile falsch oder
veraltet ist, [sagen Sie es uns](https://github.com/visadahyu/datapavan/issues), und wir korrigieren sie.

## Welches Sie wählen sollten

- **Um zu sehen, zu welchen Tracking-Unternehmen Ihre Apps Kontakt aufnehmen, und diese einfach zu blockieren:**
  TrackerControl, von F-Droid oder GitHub.
- **Um den Datenverkehr selbst anzusehen,** Verbindung für Verbindung, oder ihn zur Untersuchung zu speichern:
  PCAPdroid.
- **Um eine App nachzuschlagen, bevor Sie sie installieren:** die Berichte von εxodus, in Ihrem Browser.
- **Um eine App vom Internet abzuschneiden:** NetGuard.
- **Um möglichst viel in einer App zu haben** (verschlüsseltes DNS mit Sperrlisten, eine Firewall und WireGuard):
  RethinkDNS.
- **Um zu sehen, worauf jede App zugreifen kann, wie viel sie sendet und ob eine VPN-App, die Datapavan kennt, einen
  offiziellen Schlüssel trägt, und um zu den Einstellungen geführt zu werden, die das begrenzen, mit einer App, die selbst
  keinen Internetzugriff hat:** Datapavan Basic.
- **Um zu sehen, wohin sich Ihre Apps verbinden, während Ihr Umgehungswerkzeug in seinem Proxy-Modus daneben weiterläuft:**
  Datapavan Advanced. Es ist selbst ein VPN; ein Tool, das als VPN läuft, wird daher gestoppt, sobald Sie Datapavan Advanced
  einschalten.

Sie können mehr als eines nutzen. Den VPN-Platz von Android kann immer nur eine App gleichzeitig belegen, aber
Datapavan Basic und die Berichte von εxodus nutzen ihn nicht.

## Wo Datapavan zurückliegt

Datapavan ist das jüngste der sechs. Beide Editionen sind Vorschauversionen: Niemand außerhalb des Projekts hat ihren
Code oder ihre Sicherheit bisher begutachtet. Eine einzelne Person pflegt es. Es ist bisher weder bei Google Play noch
bei F-Droid. Getestet wird es nur auf Samsung-Telefonen und auf Android-Emulatoren. Datapavan Advanced 0.2.2 behebt fünf
Schwächen von 0.2.1, einige davon nicht vollständig: Wenn Sie diese Version haben, aktualisieren Sie bitte. [Das
Änderungsprotokoll](https://github.com/visadahyu/datapavan/blob/main/CHANGELOG.md) sagt unter „Security“, was offen
bleibt. Seither haben wir zwei Fehler gefunden, die auch 0.2.2 noch hat; sie stehen dort unter „Known“: Wenn das VPN neu
aufgebaut wird, etwa weil Sie eine App davon ausnehmen, kann ein Teil dessen, was Apps in diesem Moment herunterladen,
am VPN vorbeigehen, und ein solcher Download kann für immer stehen bleiben. Die nächste Version behebt beides. Datapavan
Advanced blockiert die Hosts bekannter Tracker und sonst nichts: kein Blockieren pro App und keine eigenen Listen. Wenn
Sie das brauchen, nehmen Sie eines der anderen.

## Nebeneinander

| | Datapavan Basic | Datapavan Advanced | TrackerControl | PCAPdroid | εxodus | NetGuard | RethinkDNS |
|---|---|---|---|---|---|---|---|
| Sucht im Code von Apps nach Trackern | Auf dem Telefon | Auf dem Telefon | Auf dem Telefon | Nein | Auf seinem Server; die App ruft die Berichte ab | Nein | Nein |
| Zeigt, wie viel jede App gesendet hat | Ja, aus der Zählung von Android | Ja | Nein | Ja, während es aufzeichnet | Nein | Ja, wenn Sie es einschalten | Ja |
| Zeigt, wohin sich jede App verbindet | Nein | Ja | Ja, die Tracking-Unternehmen; jeden Host, wenn Sie das Protokoll einschalten | Ja, während es aufzeichnet | Nein | Ja, wenn Sie es einschalten; das vollständige Protokoll ist kostenpflichtig | Ja |
| Blockiert | Nein | Bekannte Tracker, wenn Sie es einschalten | Tracker, nach Listen, oder den ganzen Internetzugriff einer App; weniger in der Version von Google Play | Kostenpflichtig: nach App, Domain oder Adresse, und schädliche Hosts | Nein | Nach App; nach Adresse, kostenpflichtig; nach einer Host-Liste, nicht in der Version von Google Play | Nach App, Domain oder Adresse und nach Listen; in der Version von Google Play Listen nur über seinen DNS-Server |
| Entschlüsselt Datenverkehr | Nie | Nie | Nein | Ja, mit einem Add-on und einem Zertifikat; bei den meisten Apps nur mit Root | Nein | Nein | Nicht beschrieben |
| Prüft, ob eine VPN-App echt ist | Ja, bei den Apps, die es kennt | Ja, bei den Apps, die es kennt | Nein | Nein | Nein | Nein | Nein |
| Belegt den VPN-Platz von Android | Nein | Ja | Ja | Ja, aber nicht mit Root | Nein | Ja | Ja |
| Funktioniert neben einem anderen VPN- oder Proxy-Tool | Ja | Ein Tool im Proxy-Modus; oder eigenes WireGuard | Eigenes WireGuard oder ein SOCKS5-Proxy für TCP | Mit Root; ohne Root ein SOCKS5-Proxy für TCP | Ja | Ein SOCKS5-Proxy für TCP | Eigenes WireGuard, mehrere gleichzeitig; SOCKS5- und HTTP-Proxys |
| Hat die Internetberechtigung | Nein | Ja | Ja | Ja | Ja | Ja | Ja |
| Was es von sich aus sendet, im Auslieferungszustand | Nichts | Die Namen, die Ihre Apps nachschlagen, verschlüsselt, wann immer ein verschlüsselter Weg antwortet, an DNS-Server, die Sie ändern können; und bei jedem Start seines VPN eine Anfrage nach einem Schlüssel, die einem dieser Server Ihre Adresse zeigt, aber keinen Namen | Nichts über Ihre Apps; es ruft seine Tracker-Liste ab | Nichts | Die Liste Ihrer installierten Apps, nachdem Sie zugestimmt haben | Nichts über Ihre Apps | Die Namen, die Ihre Apps nachschlagen, verschlüsselt, an DNS-Server, die Sie ändern können; seine Einstellungen nennen noch mehr |
| Führt einen Verlauf auf dem Telefon | Über das, was Sie geändert haben, nie über Verbindungen | Über das, was Sie geändert haben; über Verbindungen nur, wenn Sie es einschalten | Über kontaktierte Tracker, bis Sie ihn löschen | Nur, was Sie speichern | Die letzten Berichte | Wenn Sie es einschalten | Ja, sieben Tage, sofern Sie das nicht ändern |
| Braucht Root | Nein | Nein | Nein | Nein; mit Root kann es mehr | Nein | Nein | Nein |
| Preis | Kostenlos | Kostenlos | Kostenlos | Kostenlos; die Firewall, die Erkennung von Schadsoftware und ein Dateiformat sind kostenpflichtig | Kostenlos | Kostenlos; das vollständige Protokoll, Regeln nach Adresse und andere Extras sind kostenpflichtig | Kostenlos; sein eigener VPN-Dienst ist kostenpflichtig |
| Lizenz | Apache 2.0 | Apache 2.0 | GPL 3 | GPL 3 oder später | GPL 3 | GPL 3 oder später | Apache 2.0 |
| Wo Sie es bekommen | Eigene Website, GitHub | Eigene Website, GitHub | F-Droid, IzzyOnDroid, GitHub; eingeschränkt bei Google Play | Google Play, F-Droid, GitHub | Google Play, F-Droid, GitHub; die Berichte im Web | GitHub, F-Droid; eingeschränkt bei Google Play | F-Droid, GitHub, eigene Website; eingeschränkt bei Google Play |
| Älteste Android-Version | 10 | 10 | 6 | 6 | 7 | 6 | 6 |
| Erste Veröffentlichung | 2026 | 2026 | 2019 | 2019 | 2018 | 2015 | 2020 |
| Sicherheitsprüfung durch andere | Bisher keine | Bisher keine | Keine gefunden | Keine gefunden | Keine gefunden | Keine gefunden | Bisher keine, laut seiner FAQ |
| Gelesene Version | 0.2.2 | 0.2.2 | 2026.11.01 | 2.0.5 | 3.4.1 | 2.337 | 0.5.8 |

„Im Auslieferungszustand“ heißt: mit den Einstellungen, die es direkt nach der Installation hat. „Keine gefunden“
heißt, dass wir auf den eigenen Seiten des Herstellers keine genannt fanden, nicht, dass es keine gibt. Zwei weitere
Apps prüfen Signaturschlüssel und sonst kaum etwas: [Verified
Apps](https://github.com/privacyguides/verified-apps-android) und
[AppVerifier](https://github.com/soupslurpr/AppVerifier); die Zertifikate, die Datapavan kennt, stehen [auf einer
eigenen Seite](../genuine-vpn/).

## Die anderen, eines nach dem anderen

**TrackerControl** durchsucht den Code Ihrer Apps nach bekannten Trackern und zeigt, zu welchen Tracking-Unternehmen jede App
Kontakt aufnimmt und in welchen Ländern. Die Version von Google Play, TrackerControl Slim, analysiert genauso viel, blockiert
aber nur, was eine einzige Liste, die von DuckDuckGo, als gefahrlos blockierbar kennzeichnet; nehmen Sie also die Version von
F-Droid oder GitHub. Es entschlüsselt keinen Datenverkehr, und das ist so gewollt.
([Quellcode und README](https://github.com/TrackerControl/tracker-control-android),
[F-Droid](https://f-droid.org/en/packages/net.kollnig.missioncontrol.fdroid/))

**PCAPdroid** zeigt am meisten über eine einzelne Verbindung und kann Datenverkehr in einer Datei speichern, die Tools wie
Wireshark lesen. Als einziges der sechs bietet es an, Datenverkehr zu entschlüsseln, für Menschen, die Apps testen: Dafür
braucht es ein Add-on und ein Zertifikat und bei den meisten Apps ein gerootetes Telefon. Mit Root läuft es auch neben einem
anderen VPN.
([README](https://github.com/emanuele-f/PCAPdroid), [Benutzerhandbuch](https://emanuele-f.github.io/PCAPdroid/))

**εxodus** ist die Website einer gemeinnützigen Organisation, die den Code von Apps auf ihrem eigenen Server liest und
veröffentlicht, was sie findet. TrackerControl und Datapavan nutzen beide ihre Tracker-Liste. Ihre Android-App liest
auf dem Telefon keinen Code: Nachdem Sie zugestimmt haben, sendet sie die Liste Ihrer installierten Apps an den Server
und zeigt die Berichte, die es gibt, manchmal zu einer anderen Version als Ihrer.
([Berichte](https://reports.exodus-privacy.eu.org/), [die App](https://github.com/Exodus-Privacy/exodus-android-app))

**NetGuard** ist das älteste, eine Firewall für jede App, mit Regeln, die von WLAN, mobilen Daten und davon abhängen
können, ob der Bildschirm an ist. Eine App zu blockieren ist kostenlos. Seine Liste blockierter Hosts fehlt in der
Version von Google Play.
([README](https://github.com/M66B/NetGuard), [FAQ](https://github.com/M66B/NetGuard/blob/master/FAQ.md))

**RethinkDNS** kann am meisten in einer App: verschlüsseltes DNS, Sperrlisten, eine Firewall für Apps, Domains und
Adressen und mehrere WireGuard-Tunnel gleichzeitig. Die Version von Google Play hat keine Sperrlisten auf dem Telefon.
In seinen Einstellungen gibt es Schalter für das, was es Server sonst noch fragt, etwa nach den Symbolen von Websites
und danach, wer eine Adresse betreibt.
([README](https://github.com/celzero/rethink-app), [FAQ](https://rethinkdns.com/faq))

Es gibt noch andere gute Tools. Diese Seite beschränkt sich auf Open-Source-Tools, die zeigen, was Ihre Apps tun; [die
Startseite](../) vergleicht nach Arten von Tools, darunter auch App Tracking Protection von DuckDuckGo und AdGuard.
