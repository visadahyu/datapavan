---
title: "Der Code von v2rayNG lässt weiterhin jede App auf dem Telefon sein VPN beenden oder starten, nachdem sein Entwickler eine vorgeschlagene Korrektur abgelehnt hat"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "v2rayNG: Laut Code kann jede App sein VPN beenden"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG auf GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "Der Empfänger von v2rayNG für Tasker, eine Automatisierungs-App, steht jeder App auf dem Telefon offen und verlangt keine Berechtigung, sodass laut Code jede installierte App das VPN von v2rayNG aus- oder einschalten kann. Datapavan las am 19. Dezember den öffentlichen Quellcode des Entwicklers: Der neueste Code, die Vorabversion 2.4.7 vom 18. Dezember, und die neueste vollständige Version 2.3.15 enthalten ihn beide noch. Ein Pull-Request, mit dem Nutzer hätten wählen können, welche Apps ihn steuern dürfen, wurde im September eröffnet und am 28. November geschlossen, ohne übernommen zu werden."
  why: "Schaltet eine andere App das VPN aus, verbinden sich Ihre Apps ohne es, es sei denn, die Android-Einstellung „Verbindungen ohne VPN blockieren“ ist aktiv. Nutzer können „Durchgehend aktives VPN“ und diese Einstellung für v2rayNG einschalten und Apps nur aus vertrauenswürdigen Quellen installieren. Die Wirkung wurde im Code gelesen, nicht auf einem Telefon getestet."
  disputed: "Der Entwickler, 2dust, antwortete im September, die Änderung füge eine unerwünschte Einschränkung hinzu, nur wenige Nutzer verwendeten Automatisierung, und Nutzer, die sie nicht verstünden, könnten sie dann nicht mehr benutzen. Der Autor des Pull-Requests schrieb unter Berufung auf einen vertraulichen Bericht mit nicht genannter Quelle, dass zwei regierungsnahe Apps in Russland den Stopp-Befehl bereits nutzen; Datapavan hat dafür keinen Beleg gesehen."
---

## Hintergrund

v2rayNG vom Entwickler 2dust ist ein quelloffener V2Ray-Client für Android, der die Kerne Xray und v2fly unterstützt und auf GitHub veröffentlicht wird. Wie viele Apps lässt er sich über Automatisierungs-Apps wie Tasker steuern, über einen „Empfänger“: einen Teil der App, der Nachrichten, sogenannte Broadcasts, von anderen Apps annimmt. Android erlaubt einer App, einen solchen Empfänger für alle Apps offen zu deklarieren oder eine Berechtigung zu verlangen, damit nur ausgewählte Apps ihn nutzen können.

## Was geschah

Am 7. September 2026 eröffnete ein Mitwirkender den Pull-Request #6206 im Repository von v2rayNG. Darin hieß es, der exportierte Locale/Tasker-Empfänger nehme Start- und Stoppbefehle anderer installierter Apps ohne Autorisierung an, sodass eine fremde App das VPN des Nutzers stoppen könne, und es wurde eine standardmäßig ausgeschaltete Einstellung vorgeschlagen, mit der man wählen kann, welche Automatisierungs-Apps v2rayNG steuern dürfen. Am 11. September antwortete 2dust auf Chinesisch; nach dem Verständnis des Projekts: Danke, aber obwohl die Änderung der Sicherheit dient, fügt sie eine künstliche Einschränkung hinzu, die nicht gewollt ist; nur wenige Nutzer verwenden Automatisierung, und die Änderung würde Nutzer, die sie nicht verstehen, daran hindern, sie zu benutzen. 2dust schloss den Pull-Request am 28. November 2026, ohne ihn zu übernehmen.

Da die Lücke mit der Antwort des Herstellers bereits öffentlich war, war nach den Regeln des Projekts (ADR 0064) keine vertrauliche Meldung nötig. Am 19. Dezember 2026 las Datapavan den öffentlichen Quellcode des Herstellers über die API von GitHub: den neuesten Code, Commit c149b06 vom 18. Dezember, die Vorabversion 2.4.7, und die neueste vollständige Version, 2.3.15 vom 1. November 2026. Es stellte fest:

- Das Manifest der App deklariert den Empfänger com.v2ray.ang.receiver.TaskerReceiver als exportiert, für die Plug-in-Aktion von Locale/Tasker, ohne Berechtigung.
- Der Empfänger liest einen Schalter und ein Profil aus dem Broadcast. Ist der Schalter aus, stoppt er den Dienst von v2rayNG; ist er an, startet er das ausgewählte Profil oder ein anderes gespeichertes Profil, das über seine Kennung benannt wird. Er prüft nicht, wer den Broadcast gesendet hat.
- Version 2.3.15 deklariert ihn auf dieselbe Weise; das Projekt hatte im November auch das ausgelieferte Manifest von Version 2.3.14 gelesen, mit demselben Ergebnis.

Laut Code kann also jede auf dem Telefon installierte App ohne eigene Berechtigung diesen Broadcast senden und das VPN von v2rayNG aus- oder einschalten. Das wurde im Quellcode gelesen, nicht auf einem Telefon ausprobiert.

## Wer betroffen ist

Nutzer von v2rayNG unter Android, in den gelesenen Versionen, und möglicherweise Forks mit demselben Empfänger, die nicht geprüft wurden. Schaltet eine andere App das VPN aus, verbinden sich die Apps des Nutzers dann direkt, ohne VPN, es sei denn, die Android-Einstellung „Verbindungen ohne VPN blockieren“ hält sie auf. Eine andere App könnte das VPN auch starten oder es auf ein anderes gespeichertes Profil umschalten, wenn sie dessen Kennung kennt.

## Was man tun kann

Die Befundseite des Projekts schlägt vor: In den VPN-Einstellungen von Android (auf vielen Telefonen Netzwerk, dann VPN, dann das Zahnrad neben v2rayNG; der Ort unterscheidet sich je nach Hersteller) „Durchgehend aktives VPN“ und „Verbindungen ohne VPN blockieren“ einschalten, die Android dafür gebaut hat, dass Apps keine Verbindung herstellen können, solange kein VPN steht; auf das Schlüsselsymbol des VPN und die Benachrichtigung von v2rayNG achten, denn wenn sie verschwinden, ist das VPN aus; und Apps nur aus Quellen installieren, denen man vertraut. Ob die Sperreinstellung greift, wenn v2rayNG auf diese Weise gestoppt wird, wurde nicht getestet.

## Was umstritten oder unbekannt ist

Der Hersteller hält die Einschränkung für unerwünscht, wie oben beschrieben. Der Autor des Pull-Requests schrieb, ein vertraulicher Bericht, dessen Quelle nicht genannt wurde, besage, dass zwei regierungsnahe Apps in Russland v2rayNG bereits erkennen und ihm den Stoppbefehl senden; der Pull-Request selbst sagt, seine Reproduktion zeige den Mechanismus, nicht, wer ihn nutzt. Datapavan hat keinen Beleg für eine solche Nutzung gesehen. Nicht geprüft: die Wirkung auf einem Telefon, ob „Start“ unter Android 12 und neuer aus dem Hintergrund funktioniert, und Forks von v2rayNG. Eine separate Meldung zu einer anderen exportierten Komponente, Issue #6231, wurde am 7. Dezember 2026 als nicht geplant geschlossen.

## Quellen

- Datapavan, [v2rayNG: in its source, any app on the phone can stop or start its VPN through its Tasker receiver](https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md), 19. Dezember 2026.
- v2rayNG auf GitHub, [Pull-Request #6206: Add per-app access control for remote automation](https://github.com/2dust/v2rayNG/pull/6206), eröffnet am 7. September 2026, geschlossen am 28. November 2026.
- v2rayNG auf GitHub, [der Code des Empfängers in Commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/receiver/TaskerReceiver.kt#L21-L41) und [seine Deklaration im Manifest](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/AndroidManifest.xml#L393-L401).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19. Dezember 2026.
