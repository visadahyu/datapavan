---
title: "Datapavans Labor: Pars VPN betrieb auf dem Telefon einen offenen Proxy ohne Passwort, solange es verbunden war"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "Pars VPN öffnete einen Proxy ohne Passwort auf dem Telefon"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Solange Pars VPN 1.11.1, bei Google Play als Iran IP Connect gelistet, verbunden war, lief auf dem Telefon ein Proxy, der SOCKS5 und HTTP über TCP sowie SOCKS5 über UDP ohne Passwort annahm. Datapavan stellte das am 12. November 2026 auf seinem eigenen Telefon mit Android 11 fest und meldete es am 19. Dezember an Google Play. Version 1.11.4, am 16. Dezember aktualisiert, wurde nicht getestet."
  why: "Andere Apps auf dem Telefon könnten ihren Datenverkehr ohne Ihre Zustimmung über den Server von Pars VPN schicken und am offenen Port erkennen, dass das VPN läuft. Eine App mit Internetzugriff kann einen solchen Port erreichen, doch das Labor testete aus der Shell des Telefons selbst, nicht aus einer zweiten App, und prüfte nicht, ob darüber noch etwas anderes offenliegt. Solange keine korrigierte Version bekannt ist, verbinden Sie sich nur, während Sie die App nutzen, die es braucht, trennen Sie danach die Verbindung und installieren Sie Apps nur aus Quellen, denen Sie vertrauen."
  disputed: "Der Hersteller wurde nicht vorab informiert: Der Eigentümer der App ließ sich nicht ermitteln, daher ging die Meldung stattdessen an Google Play. Der Hersteller hat sich öffentlich nicht geäußert."
---

## Hintergrund

Pars VPN ist bei Google Play als „Iran IP Connect“ des Entwicklers „EverythingStudio“ eingetragen. Laut seinem Eintrag besteht sein Hauptzweck darin, Nutzern eine iranische IP-Adresse zu geben, damit sie aus dem Ausland iranische Websites und Dienste wie Banken und Behördenportale erreichen können, und es sei kein klassischer VPN-Dienst. Am 19. Dezember 2026 zeigte der Eintrag mehr als 100.000 Downloads, Werbung und In-App-Käufe. Viele VPN-Apps betreiben einen kleinen Proxy im Telefon; verlangt ein solcher Proxy kein Passwort, können andere Apps auf demselben Telefon ihn nutzen. Lokale Proxy-Ports ohne Passwort in VPN-Apps wurden schon früher öffentlich gemeldet, etwa im Issue-Tracker von v2rayNG im April 2026.

## Was geschah

Am 12. November 2026 testete Datapavan Version 1.11.1 der App, aus Google Play installiert, auf dem eigenen Telefon des Projekts mit Android 11, während die App in ihrem VPN-Modus verbunden war. Die Tests liefen über die Shell des Telefons selbst und die interne Loopback-Adresse des Telefons, nicht über eine zweite App.

Der Befund: Solange Pars VPN verbunden ist, betreibt es auf dem Telefon einen Proxy unter 127.0.0.1, Port 1080, der kein Passwort verlangt.

- Er nahm SOCKS5-Verbindungen ohne Passwort an, selbst von einem Client, der eines anbot.
- Derselbe Port funktionierte als HTTP-Proxy: Eine Anfrage nach einer Testseite lief über den Server des VPN, und die Seite kam zurück.
- Er leitete auch UDP ohne Passwort weiter: Eine DNS-Anfrage an einen öffentlichen Resolver lief über den Server des VPN, und die Antwort kam zurück.
- Als eine andere App das VPN des Telefons übernahm, beendete Android das VPN von Pars VPN, und der Port wurde geschlossen.

Nichts im Menü der App schaltet diesen Proxy ein oder aus; er ist immer da, wenn das VPN verbunden ist.

Nach der Regel des Projekts für Apps, deren Eigentümer sich nicht ermitteln lässt (ADR 0064, Entscheidung 4), wurde der Hersteller nicht zuerst informiert. Das Signaturzertifikat der App nennt niemanden, und die Entwicklerangaben im Store-Eintrag ließen sich nicht mit dem Unterzeichner verbinden. Das Projekt meldete die App am 19. Dezember 2026 über das Formular für Richtlinienverstöße von Google Play, unter Device and Network Abuse, ohne Angaben zur Reproduktion, und veröffentlichte den Befund am selben Tag. Es werden keine Reproduktionsschritte veröffentlicht.

## Wer betroffen ist

Nutzer von Pars VPN Version 1.11.1 unter Android, solange das VPN verbunden ist. Der Eintrag zeigte Version 1.11.4, aktualisiert am 16. Dezember 2026, die nicht getestet wurde.

## Was man tun kann

Die Befundseite des Projekts schlägt vor: Verbinden Sie Pars VPN nur, während Sie die App nutzen, die es braucht, und trennen Sie danach die Verbindung, da der Port schließt, wenn das VPN aus ist; installieren Sie Apps nur aus Quellen, denen Sie vertrauen, da andere Apps auf dem Telefon den Proxy nutzen könnten, solange Pars VPN läuft; und installieren Sie, falls die App aus Google Play verschwindet, keine Kopien von unbekannten Websites oder Kanälen, da eine installierte Kopie weiter funktioniert, aber keine Updates bekommt. Für persönliche Hilfe nennt das Digital First Aid Kit kostenlose Hilfetelefone, darunter die Digital Security Helpline von Access Now. Eine korrigierte Version ist nicht bekannt.

## Was umstritten oder unbekannt ist

Das Labor erreichte den Port über die Shell des Telefons. Eine gewöhnliche App mit Internetzugriff kann denselben Loopback-Port erreichen, so funktioniert Android, ein Test aus einer zweiten App wurde aber nicht durchgeführt. Nicht geprüft: andere Versionen, darunter 1.11.4; ob vom VPN ausgenommene Apps den Port erreichen können; ob andere Geräte im selben WLAN es können; eine vollständige SOCKS5-Verbindung über TCP (diese Prüfung endete bei der Begrüßung); und ob eine App über den Port die Adresse des VPN-Servers erfahren kann. Die Tests zeigten, dass der Port Datenverkehr über den Server des VPN leitet; ob er sonst etwas offenlegt, wurde nicht getestet. Der Hersteller hat sich nicht öffentlich geäußert. Der Befund beruht auf einem Telefon, einer Version und einem Tag.

## Quellen

- Datapavan, [Pars VPN ("Iran IP Connect") 1.11.1: an open proxy on the phone while it is connected](https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md), 19. Dezember 2026.
- Google Play, [Eintrag von Iran IP Connect](https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn), gelesen am 21. Dezember 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19. Dezember 2026.
- v2rayNG, [Issue #5467](https://github.com/2dust/v2rayNG/issues/5467), April 2026.
