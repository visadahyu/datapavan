---
title: "v2rayNG, NekoBox, FlClash und Clash Mi sind standardmäßig so eingestellt, dass sie für manche DNS-Anfragen Server von Alibaba oder Tencent nutzen"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG auf GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan las am 19. Dezember den öffentlichen Quellcode von vier Android-Apps, die Menschen mit Proxyservern nutzen. Jede löst manche Namen auf dem Telefon selbst auf, direkt von der eigenen Netzwerkadresse des Nutzers, und ihre Standardeinstellungen nennen dafür AliDNS, betrieben von Alibaba, oder DNSPod, betrieben von Tencent: v2rayNG für die Websites, die seine Regeln am Tunnel vorbeischicken; NekoBox für diese und für die Namen der Proxyserver, mit denen es sich verbindet; FlClash, sobald ein Profil keine eigenen DNS-Einstellungen mitbringt; Clash Mi in jeder DNS-Serverliste, die es festlegt, vor den Servern von Google und Cloudflare. Wie der Kern von FlClash und Clash Mi diese Listen nutzt und welche Namen er auf dem Telefon auflöst, wurde nicht gelesen. Das Repository von NekoBox ist archiviert; die anderen drei werden gepflegt."
  why: "Wer einen solchen Server betreibt, erfährt diese Namen und die Adresse, die gefragt hat, nicht aber den Datenverkehr selbst. In den Einstellungen jeder App können Sie den direkten DNS-Server, bei Clash Mi und FlClash auch die DNS-Listen, auf einen Server ändern, dem Sie vertrauen."
  disputed: "Die Entwickler wurden nicht gefragt, wie es Datapavans veröffentlichte Regel für das eigene Verhalten einer App vorsieht. Datapavan hat die Issue-Tracker der Apps nicht nach früheren Diskussionen über diese Voreinstellungen durchsucht."
---
