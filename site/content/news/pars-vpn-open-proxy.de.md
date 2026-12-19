---
title: "Datapavans Labor: Pars VPN ließ jede App auf dem Telefon ohne Passwort seine Verbindung nutzen"
date: 2026-12-19
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Solange Pars VPN 1.11.1, bei Google Play als Iran IP Connect gelistet, verbunden war, lief auf dem Telefon ein Proxy, der SOCKS5 und HTTP über TCP sowie SOCKS5 über UDP ohne Passwort annahm. Datapavan stellte das am 12. November 2026 auf seinem eigenen Telefon mit Android 11 fest und meldete es am 19. Dezember an Google Play. Version 1.11.4, seit dem 16. Dezember gelistet, wurde nicht getestet."
  why: "Jede andere App auf dem Telefon kann ihren Datenverkehr ohne Ihre Zustimmung über den Server von Pars VPN schicken und erkennen, dass das VPN läuft; soweit getestet, kann sie darüber nicht Ihre Nachrichten oder Dateien lesen. Solange keine korrigierte Version bekannt ist, verbinden Sie sich nur, während Sie die App nutzen, die es braucht, trennen Sie danach die Verbindung und installieren Sie Apps nur aus Quellen, denen Sie vertrauen."
  disputed: "Der Hersteller wurde nicht vorab informiert: Wer die App veröffentlicht, ließ sich nicht überprüfen, und dass der Proxy absichtlich ist, lässt sich nicht ausschließen. Der Hersteller hat sich öffentlich nicht geäußert."
---
