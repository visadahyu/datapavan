---
title: "Datapavans Labor: Pars VPN betrieb auf dem Telefon einen offenen Proxy ohne Passwort, solange es verbunden war"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Solange Pars VPN 1.11.1, bei Google Play als Iran IP Connect gelistet, verbunden war, lief auf dem Telefon ein Proxy, der SOCKS5 und HTTP über TCP sowie SOCKS5 über UDP ohne Passwort annahm. Datapavan stellte das am 12. November 2026 auf seinem eigenen Telefon mit Android 11 fest und meldete es am 19. Dezember an Google Play. Version 1.11.4, am 16. Dezember aktualisiert, wurde nicht getestet."
  why: "Andere Apps auf dem Telefon könnten ihren Datenverkehr ohne Ihre Zustimmung über den Server von Pars VPN schicken und am offenen Port erkennen, dass das VPN läuft. Eine App mit Internetzugriff kann einen solchen Port erreichen, doch das Labor testete aus der Shell des Telefons selbst, nicht aus einer zweiten App, und prüfte nicht, ob darüber noch etwas anderes offenliegt. Solange keine korrigierte Version bekannt ist, verbinden Sie sich nur, während Sie die App nutzen, die es braucht, trennen Sie danach die Verbindung und installieren Sie Apps nur aus Quellen, denen Sie vertrauen."
  disputed: "Der Hersteller wurde nicht vorab informiert: Der Eigentümer der App ließ sich nicht ermitteln, daher ging die Meldung stattdessen an Google Play. Der Hersteller hat sich öffentlich nicht geäußert."
---
