---
title: "Der Code von v2rayNG lässt weiterhin jede App auf dem Telefon sein VPN beenden oder starten, nachdem sein Entwickler eine vorgeschlagene Korrektur abgelehnt hat"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG auf GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "Der Empfänger von v2rayNG für Tasker, eine Automatisierungs-App, steht jeder App auf dem Telefon offen und verlangt keine Berechtigung, sodass laut Code jede installierte App das VPN von v2rayNG aus- oder einschalten kann. Datapavan las am 19. Dezember den öffentlichen Quellcode des Entwicklers: Der neueste Code, die Vorabversion 2.4.7 vom 18. Dezember, und die neueste vollständige Version 2.3.15 enthalten ihn beide noch. Ein Pull-Request, mit dem Nutzer hätten wählen können, welche Apps ihn steuern dürfen, wurde im September eröffnet und am 28. November geschlossen, ohne übernommen zu werden."
  why: "Schaltet eine andere App das VPN aus, verbinden sich Ihre Apps ohne es, es sei denn, die Android-Einstellung „Verbindungen ohne VPN blockieren“ ist aktiv. Nutzer können „Durchgehend aktives VPN“ und diese Einstellung für v2rayNG einschalten und Apps nur aus vertrauenswürdigen Quellen installieren. Die Wirkung wurde im Code gelesen, nicht auf einem Telefon getestet."
  disputed: "Der Entwickler, 2dust, antwortete im September, die Änderung füge eine unerwünschte Einschränkung hinzu, nur wenige Nutzer verwendeten Automatisierung, und Nutzer, die sie nicht verstünden, könnten sie dann nicht mehr benutzen. Der Autor des Pull-Requests schrieb unter Berufung auf einen vertraulichen Bericht mit nicht genannter Quelle, dass zwei regierungsnahe Apps in Russland den Stopp-Befehl bereits nutzen; Datapavan hat dafür keinen Beleg gesehen."
---
