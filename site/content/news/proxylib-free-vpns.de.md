---
title: "Kostenlose VPN-Apps bei Google Play machten Telefone heimlich zu Proxys"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "Die Forscher von HUMAN listeten 28 Apps bei Google Play auf, darunter 17 kostenlose VPNs, die Android-Geräte über eine versteckte Code-Bibliothek, PROXYLIB, zu Proxy-Knoten machten; LumiApps bot sie später auch App-Herstellern als Monetarisierungs-SDK an. Google entfernte alle 28 und erklärte, Play Protect deaktiviere sie."
  why: "Ein kostenloses VPN kann Ihre Verbindung für den Datenverkehr anderer nutzen, und die Anzeichen sind womöglich nur langsames Internet oder gesperrte Seiten."
  disputed: "Die Verbindung zum Proxy-Verkäufer Asocks ist die eigene Einschätzung von HUMAN, und es ist unklar, wie viel die Entwickler der Apps wussten."
---

## Hintergrund

Ein Residential-Proxy-Netz verkauft die Nutzung der Internetanschlüsse gewöhnlicher Menschen, damit der Datenverkehr seiner Kunden von Heimadressen zu kommen scheint. HUMAN, ein Sicherheitsunternehmen, merkt an, dass Kriminelle solche Netze nutzen, um Password Spraying, Werbebetrug und Credential Stuffing zu verschleiern, und dass manche dieser Netze aufgebaut werden, indem versteckter Code in Apps gesteckt wird, die Menschen unwissentlich installieren.

## Was geschah

Im Mai 2023 fanden Forscher eines Messunternehmens, IAS, heraus, dass eine kostenlose VPN-App, Oko VPN, die Telefone, auf denen sie lief, zu Proxy-Knoten machte; Google entfernte sie aus Google Play. Darauf aufbauend fand das Satori-Team von HUMAN 28 weitere Apps bei Google Play mit derselben versteckten Code-Bibliothek, die es PROXYLIB nannte, und veröffentlichte seine Befunde am 26. März 2024. Malwarebytes berichtet, dass 17 der 28 kostenlose VPNs waren.

Startete eine dieser Apps, registrierte sie das Telefon bei einem Steuerserver und öffnete eine dauerhafte Verbindung, über die der Webverkehr anderer Menschen weitergeleitet wurde, ohne dass der Nutzer davon wusste. Der Code startete mit dem Telefon neu und lief als Vordergrunddienst, um aktiv zu bleiben.

Ab Ende Mai 2023 sah HUMAN eine spätere Version, die LumiApps als „Monetarisierungs“-SDK anbot und die dieselbe Serverinfrastruktur nutzte. App-Hersteller konnten es in ihre Apps einbauen, und jeder konnte die Installationsdatei einer App hochladen, um das SDK ohne den Quellcode hinzufügen zu lassen. HUMAN fand Hunderte Apps mit dem SDK in App-Verzeichnissen Dritter, meist veränderte Versionen bekannter Apps, und mehrere Entwickler, die es in Apps bei Google Play eingebaut hatten. HUMAN fand außerdem Belege, die PROXYLIB mit Asocks verbinden, einem Unternehmen, das Residential Proxys verkauft: Es sah Anfragen an Asocks über sein eigenes infiziertes Testtelefon hinausgehen.

Nach der Forschung von HUMAN entfernte Google die 28 Apps aus Google Play. Laut HUMAN schützt Google Play Protect, auf Android-Geräten mit Google-Play-Diensten standardmäßig aktiv, Nutzer nun vor PROXYLIB und kann vor solchen Apps warnen oder sie blockieren, auch wenn sie von außerhalb von Google Play stammen.

## Wer betroffen ist

Android-Nutzer, die eine der 28 Apps aus Google Play installiert haben, die meisten davon kostenlose VPNs, oder eine der veränderten Apps mit dem SDK von LumiApps von Websites Dritter. Die Liste der Paketnamen von HUMAN enthält Apps wie com.okovpn.app, com.yellowflashvpn, com.fastflyvpn und com.turbotunnelvpn. HUMAN stellte fest, dass die iOS-Version von Oko VPN nicht bösartig war.

## Was man tun kann

Malwarebytes rät, jede der aufgeführten Apps zu deinstallieren, die vor ihrer Entfernung aus Google Play installiert wurde, keine Apps von Websites Dritter zu installieren und keine kostenlosen VPNs zu installieren. Es merkt an, dass Betroffene langsames Internet bemerken könnten, weil andere ihre Bandbreite nutzen, und dass ihre IP-Adresse irgendwann von Websites gesperrt werden könnte. HUMAN verweist auf Google Play Protect, das auf Geräten mit Google-Play-Diensten standardmäßig aktiv ist.

## Was umstritten oder unbekannt ist

Die Verbindung zu Asocks ist eine Einschätzung von HUMAN: Es sagt, es gehe davon aus, dass die Betreiber den Zugang über Asocks verkaufen. Die Website von Asocks gibt keine Auskunft darüber, wie seine Residential Proxys beschafft werden, merkt HUMAN an. Wie viel der Entwickler jeder App wusste, ist nicht klar: Der Dienst von LumiApps erlaubte es jedem, das SDK in eine bestehende App einzufügen. Wie viele Telefone eingebunden wurden, steht nicht im Bericht von HUMAN.

## Quellen

- BleepingComputer, [Bericht über die kostenlosen VPN-Apps bei Google Play, die Telefone zu Proxys machten](https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/), März 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1. April 2024.
- HUMAN Satori Threat Intelligence, [PROXYLIB and LumiApps Transform Mobile Devices into Proxy Nodes](https://www.humansecurity.com/learn/blog/satori-threat-intelligence-alert-proxylib-and-lumiapps-transform-mobile-devices-into-proxy-nodes/), 26. März 2024.
