---
title: "Studie ordnet VPN-Apps mit über 700 Millionen Downloads drei Familien zu"
date: 2025-08-14
categories: ["vpns", "flaws"]
params:
  head: "VPN-Apps mit über 700 Mio. Downloads: drei Familien"
  source: "Mixon-Baca, Knockel and Crandall (FOCI 2025)"
  link: "https://petsymposium.org/foci/2025/foci-2025-0008.php"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/"
  what: "Forscher ordneten Android-VPN-Apps mit zusammen über 700 Millionen Downloads bei Google Play drei Familien zu, die wie getrennte Unternehmen aussehen. Manche teilen fest einprogrammierte Passwörter, mit denen laut der Studie ein Angreifer den Datenverkehr entschlüsseln könnte."
  why: "Eine VPN-App sieht Ihren gesamten Datenverkehr, und der Eintrag im Store zeigt womöglich nicht, wer sie betreibt oder wie gut sie Sie schützt."
  disputed: "Help Net Security stellte später klar, dass nicht alle untersuchten Anbieter ihre Eigentümer bewusst verbergen. Getrennt davon sagte der Entwickler von Snap VPN 2025 dem Tech Transparency Project, er arbeite unabhängig und habe keine Verbindung zu Qihoo 360."
---

## Hintergrund

Eine VPN-App transportiert den gesamten Internetverkehr eines Telefons, daher müssen ihre Nutzer dem Betreiber vertrauen. Frühere Berichte, von VPN Pro und dann vom Tech Transparency Project (TTP), hatten mehrere scheinbar getrennte VPN-Anbieter, darunter Innovative Connecting, Autumn Breeze und Lemon Clove, mit einem einzigen Eigentümer und mit Qihoo 360 in Verbindung gebracht, einem chinesischen Sicherheitsunternehmen, das die USA im Juni 2020 mit Sanktionen belegten. Shadowsocks, ein Protokoll, das viele dieser Apps nutzen, wurde entwickelt, um Zensur zu umgehen, nicht um Datenverkehr vertraulich zu halten, wie die Forscher betonen.

## Was geschah

In einem Paper beim Workshop FOCI 2025 untersuchten Benjamin Mixon-Baca von der Arizona State University, Jeffrey Knockel von Citizen Lab und dem Bowdoin College sowie Jedidiah Crandall von der Arizona State University beliebte Android-VPN-Apps. Anhand von Firmenunterlagen, dem Code der Apps und ihrem Netzwerkverkehr ordneten sie scheinbar unterschiedliche Anbieter drei Familien zu, deren Apps zusammen mehr als 700 Millionen Downloads bei Google Play haben.

- **Familie A:** Innovative Connecting, Autumn Breeze und Lemon Clove, mit acht Apps, darunter Turbo VPN, VPN Proxy Master, Snap VPN und VPN Monster. Die Apps hatten nahezu identischen Code und gemeinsame Server. Sie enthielten ein fest einprogrammiertes Shadowsocks-Passwort, verschlüsselt mit schwachen, veralteten Einstellungen. Die Forscher zeigten, dass jemand, der ein solches Passwort kennt und den Verkehr zwischen App und Server beobachten kann, ihn entschlüsseln kann. Auch ohne die Standortberechtigung ermittelten die Apps die Postleitzahl der öffentlichen IP-Adresse des Nutzers und schickten sie an einen Firebase-Server, obwohl ihre Datenschutzerklärungen sagten, sie erfassten keine Adressen.
- **Familie B:** fünf Anbieter mit acht Apps, darunter Global VPN, XY VPN und Super Z VPN. Sie unterstützen nur Shadowsocks, wählen eines von 14 fest einprogrammierten Passwörtern, und alle ihre Server liegen bei einem Hosting-Unternehmen. Die Datenschutzerklärungen zweier dieser Apps nennen ausdrücklich Innovative Connecting.
- **Familie C:** zwei Anbieter, hinter X-VPN und Fast Potato VPN, die ein eigenes Tunnelprotokoll, denselben vorab geteilten Schlüssel und dieselben Code-Schutzmaßnahmen teilen.

Die Apps aller drei Familien waren zudem für einen Angriff anfällig, bei dem jemand im Netzwerk erschließen kann, mit wem das Telefon kommuniziert. Help Net Security berichtete am 19. August 2025 über das Paper.

## Wer betroffen ist

Nutzer der genannten Android-Apps von Google Play, in jedem Land. Die Forscher weisen darauf hin, dass die Kommunikation der Nutzer mit einem fest einprogrammierten Passwort für Lauscher stärker offenliegen kann als ganz ohne VPN. Sie fanden außerdem drei der analysierten Apps ohne erkennbare Verbindungen zu anderen VPNs.

## Was man tun kann

Die Forscher raten Nutzern, Shadowsocks dieser Anbieter vorerst zu meiden, bis sie die Probleme beheben, und Nutzern, denen Privatsphäre wichtig ist, Shadowsocks allgemeiner zu meiden, auch in diesen Apps, da es nicht für Privatsphäre entwickelt wurde. Sie ergänzen, dass VPN-Anbieter, die Shadowsocks nutzen, die Nutzer offen über die Risiken informieren sollten.

## Was umstritten oder unbekannt ist

Am 29. August 2025 änderte Help Net Security seinen Artikel, um klarzustellen, dass nicht alle behandelten Anbieter ihre Eigentumsverhältnisse absichtlich verschleiern und dass die Forscher keine versteckten Verbindungen zwischen allen untersuchten Apps gefunden haben. Im Juni 2025 erklärte Autumn Breeze, bei Google Play als Entwickler von Snap VPN geführt, gegenüber TTP, es sei in Singapur eingetragen, „arbeite unabhängig“ und habe „keine Verbindung zu Qihoo 360“. TTP schreibt, Qihoo 360 habe Autumn Breeze einmal übernommen und es offenbar 2020, kurz nach den Sanktionen, verkauft, doch in den Unterlagen von Autumn Breeze sei weiterhin ein Direktor eingetragen, dessen Name mit dem einer Person übereinstimmt, die die Mobilsicherheitssparte von Qihoo 360 leitete. Das Paper sagt nicht, ob die Anbieter die Probleme nach der Veröffentlichung behoben haben.

## Quellen

- Benjamin Mixon-Baca, Jeffrey Knockel und Jedidiah R. Crandall, [Hidden Links: Analyzing Secret Families of VPN Apps](https://petsymposium.org/foci/2025/foci-2025-0008.php), Free and Open Communications on the Internet (FOCI) 2025, Heft 2, Seiten 18–27.
- Help Net Security, [Android VPN apps used by millions are covertly connected AND insecure](https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/), 19. August 2025, aktualisiert am 29. August 2025.
- Tech Transparency Project, [Spot Check: Apple and Google Still Have a Chinese VPN Problem](https://www.techtransparencyproject.org/articles/spot-check-apple-and-google-still-have-a-chinese-vpn-problem), 12. Juni 2025.
