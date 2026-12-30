---
title: "Kostenlose VPN-Apps bei Google Play machten Telefone heimlich zu Proxys"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  head: "Kostenlose VPN-Apps machten Telefone heimlich zu Proxys"
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "Die Forscher von HUMAN listeten 28 Apps bei Google Play auf, darunter 17 kostenlose VPNs, die Android-Geräte über eine versteckte Code-Bibliothek, PROXYLIB, zu Proxy-Knoten machten; ein SDK namens LumiApps kann sie ebenfalls laden. Die Apps wurden aus Google Play entfernt, und laut Malwarebytes schützt Play Protect Nutzer nun vor PROXYLIB."
  why: "Ein kostenloses VPN kann Ihre Verbindung für den Datenverkehr anderer nutzen, und die Anzeichen sind womöglich nur langsames Internet oder gesperrte Seiten."
  disputed: "Die Verbindung zum Proxy-Verkäufer Asocks ist die eigene Einschätzung von HUMAN, und es ist unklar, wie viel die Entwickler der Apps wussten."
---

## Hintergrund

Ein Residential-Proxy-Netz verkauft die Nutzung der Internetanschlüsse gewöhnlicher Menschen, damit der Datenverkehr seiner Kunden von Heimadressen zu kommen scheint. Malwarebytes merkt an, dass Kriminelle solche Netze für Werbebetrug, Password Spraying und Credential Stuffing nutzen. The Hacker News ergänzt, dass manche dieser Netze entstehen, indem Menschen dazu gebracht werden, Apps zu installieren, die ihre Geräte zu einem Teil des Netzes machen.

## Was geschah

Das Satori-Team des Sicherheitsunternehmens HUMAN fand 28 Apps bei Google Play mit einer versteckten Code-Bibliothek, die es PROXYLIB nannte und die die Telefone, auf denen sie liefen, zu Proxy-Knoten machte. Malwarebytes berichtet, dass 17 der 28 kostenlose VPNs waren.

Die Apps nahmen Kontakt zu einem entfernten Server auf, meldeten das Telefon im Proxy-Netz an und bearbeiteten Anfragen, die von dort kamen, ohne dass der Nutzer davon wusste, berichtet The Hacker News.

HUMAN fand außerdem ein SDK, LumiApps, mit dem sich PROXYLIB laden lässt. App-Hersteller konnten es in ihre Apps einbauen, und The Hacker News berichtet, dass LumiApps auch jeden die Installationsdatei einer App hochladen ließ, selbst die einer legitimen App, um das SDK hinzufügen zu lassen. HUMAN fand Hunderte Apps in App-Verzeichnissen Dritter, die LumiApps offenbar nutzten, berichtet Malwarebytes. HUMAN brachte PROXYLIB außerdem mit Asocks in Verbindung, einem Unternehmen, das Zugang zu Proxy-Knoten verkauft, berichtet Malwarebytes.

Nach der Forschung von HUMAN wurden die 28 Apps aus Google Play entfernt. Laut Malwarebytes schützt Google Play Protect, auf Android-Geräten mit Google-Play-Diensten standardmäßig aktiv, Nutzer nun automatisch vor PROXYLIB.

## Wer betroffen ist

Android-Nutzer, die eine der 28 Apps aus Google Play installiert haben, die meisten davon kostenlose VPNs, oder eine der veränderten Apps mit dem SDK von LumiApps von Websites Dritter.

## Was man tun kann

Malwarebytes rät, jede der aufgeführten Apps zu deinstallieren, die vor ihrer Entfernung aus Google Play installiert wurde, keine Apps von Websites Dritter zu installieren und keine kostenlosen VPNs zu installieren. Es merkt an, dass Betroffene langsames Internet bemerken könnten, weil andere ihre Bandbreite nutzen, und dass ihre IP-Adresse irgendwann von Websites gesperrt werden könnte.

## Was umstritten oder unbekannt ist

Die Verbindung zu Asocks ist eine Einschätzung von HUMAN, von der es laut eigener Aussage gegenüber Help Net Security in hohem Maße überzeugt ist. Es merkte auch an, dass die Website von Asocks keine Auskunft darüber gibt, wie seine Residential Proxys beschafft werden. Wie viel der Entwickler jeder App wusste, ist nicht klar: Laut HUMAN konnte ein Entwickler LumiApps nutzen, ohne zu wissen, was es im Hintergrund tat. Die Quellen sagen nicht, wie viele Telefone eingebunden wurden, und The Hacker News zählt 29 Apps, nicht 28.

## Quellen

- Help Net Security, [Apps secretly turning devices into proxy network nodes removed from Google Play](https://www.helpnetsecurity.com/2024/03/26/smartphone-apps-proxy-network/), 26. März 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1. April 2024.
- The Hacker News, [Malicious Apps Caught Secretly Turning Android Phones into Proxies for Cybercriminals](https://thehackernews.com/2024/04/malicious-apps-caught-secretly-turning.html), 1. April 2024.
