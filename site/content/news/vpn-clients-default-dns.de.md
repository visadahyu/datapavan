---
title: "v2rayNG, NekoBox, FlClash und Clash Mi sind standardmäßig so eingestellt, dass sie für manche DNS-Anfragen Server von Alibaba oder Tencent nutzen"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  head: "v2rayNG, NekoBox, FlClash, Clash Mi: Alibaba im Standard-DNS"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG auf GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan las am 19. Dezember den öffentlichen Quellcode von vier Android-Apps, die Menschen mit Proxyservern nutzen. Jede löst manche Namen auf dem Telefon selbst auf, direkt von der eigenen Netzwerkadresse des Nutzers, und ihre Standardeinstellungen nennen dafür AliDNS, betrieben von Alibaba, oder DNSPod, betrieben von Tencent: v2rayNG für die Websites, die seine Regeln am Tunnel vorbeischicken; NekoBox für diese und für die Namen der Proxyserver, mit denen es sich verbindet; FlClash, sobald ein Profil keine eigenen DNS-Einstellungen mitbringt; Clash Mi in jeder DNS-Serverliste, die es festlegt, vor den Servern von Google und Cloudflare. Wie der Kern von FlClash und Clash Mi diese Listen nutzt und welche Namen er auf dem Telefon auflöst, wurde nicht gelesen. Das Repository von NekoBox ist archiviert; die anderen drei werden gepflegt."
  why: "Wer einen solchen Server betreibt, erfährt diese Namen und die Adresse, die gefragt hat, nicht aber den Datenverkehr selbst. In den Einstellungen jeder App können Sie den direkten DNS-Server, bei Clash Mi und FlClash auch die DNS-Listen, auf einen Server ändern, dem Sie vertrauen."
  disputed: "Die Entwickler wurden nicht gefragt, wie es Datapavans veröffentlichte Regel für das eigene Verhalten einer App vorsieht. Datapavan hat die Issue-Tracker der Apps nicht nach früheren Diskussionen über diese Voreinstellungen durchsucht."
---

## Hintergrund

Bevor ein Telefon eine Verbindung zu einer Website herstellt, schlägt es den Namen der Website bei einem DNS-Resolver nach, der den Namen in eine Adresse übersetzt. Wer diesen Resolver betreibt, erfährt jeden Namen und die Adresse, die gefragt hat. Apps, die Menschen mit Proxy-Servern nutzen, oft um Zensur zu umgehen, lösen manche Namen selbst auf dem Telefon auf statt über den Proxy-Server: die Namen von Websites, die sie außerhalb des Tunnels schicken („direct“), und manche eigenen Abfragen. Diese Abfragen gehen direkt, von der eigenen Netzwerkadresse des Nutzers, an einen in der App eingestellten Resolver.

## Was geschah

Am 19. Dezember 2026 las Datapavan den öffentlichen Quellcode von vier solchen Android-Apps, jeweils beim neuesten Commit des Hauptzweigs, über die API von GitHub, und prüfte die neueste Version, wo sie abwich. Sein Labor hatte zudem eine dieser Voreinstellungen im Einsatz gesehen. Es stellte fest:

- **v2rayNG** (neuester Code vom 18. Dezember, die Vorabversion 2.4.7): Sein „inländischer“ Resolver, in den Einstellungen als direktes DNS angezeigt, ist standardmäßig 223.5.5.5, AliDNS, betrieben von Alibaba. Er löst die Namen auf, die seine Routing-Regeln direkt schicken, und diese Abfragen gehen außerhalb des Tunnels. Mit dem Standard-Regelsatz sind diese Namen lokale Namen, die Namen öffentlicher Resolver in China und als chinesisch geführte Websites; wer andere Regeln wählt oder direkte Regeln für andere Websites hinzufügt, schickt diese Namen an denselben Resolver, sofern er ihn nicht ändert.
- **NekoBox** (Version 1.4.2, 9. Februar 2026): Sein direkter Resolver ist standardmäßig AliDNS über HTTPS, und darüber löst er die Namen der Proxy-Server, mit denen sich der Nutzer verbindet, den Namen seines entfernten Resolvers und die Namen auf, die seine Regeln direkt schicken. Bei einem Laborlauf im November 2026 wurde beobachtet, wie die eigene Verbindung von NekoBox 1.4.2 zu 223.5.5.5 auf Port 443 ging. Sein Repository ist archiviert und schreibgeschützt, daher ist keine Änderung dieser Voreinstellung zu erwarten.
- **FlClash** (17. Dezember, gleich in Version v0.9.6): Bringt ein Profil keine eigenen DNS-Einstellungen mit, schaltet es DNS mit zwei Resolvern ein, DNSPod über HTTPS, betrieben von Tencent, und AliDNS über HTTPS. Schaltet der Nutzer die eigenen DNS-Einstellungen der App ein, setzen die Ausgangswerte wieder chinesische Resolver an die erste Stelle.
- **Clash Mi** (18. Dezember, gleich in Version v1.0.34.2003): Standardmäßig ersetzt es die DNS-Einstellungen eines Profils durch seine eigenen, und jede seiner vier Resolver-Listen beginnt mit AliDNS (223.5.5.5) und DNSPod (119.29.29.29), vor denen von Google und Cloudflare.

Nach der Regel des Projekts für das eigene Verhalten einer App (ADR 0064, Entscheidung 1) wird dies direkt veröffentlicht, und die Hersteller wurden nicht zuerst gefragt.

## Wer betroffen ist

Nutzer dieser vier Apps unter Android. Alibaba oder Tencent können einige der Namen erfahren, die das Telefon des Nutzers nachschlägt, zusammen mit der eigenen Netzwerkadresse des Nutzers: bei v2rayNG und NekoBox die Namen direkt geschickter Websites und bei NekoBox außerdem die Namen der Proxy-Server, mit denen sich der Nutzer verbindet, unabhängig von den Regeln. Bei FlClash und Clash Mi bestehen die Listen für solche Namen aus diesen Resolvern oder werden von ihnen angeführt. Es geht um Namen, nicht um die Inhalte des Datenverkehrs des Nutzers, und der Proxy-Server transportiert weiterhin den Verkehr, den die Regeln über ihn schicken. Bei v2rayNG und NekoBox sind die Resolver für Namen, die über den Proxy geschickt werden, standardmäßig die von Cloudflare und Google.

## Was man tun kann

Jede App hat Einstellungen, um diese Resolver zu ändern. Die Befundseite des Projekts schlägt vor, in den DNS-Einstellungen jeder App den direkten (oder „inländischen“) Resolver und bei Clash Mi und FlClash jede Liste auf einen Resolver zu setzen, dem man vertraut; bei FlClash ersetzt auch ein Profil mit eigenen DNS-Einstellungen die Voreinstellung. NekoBox wird nicht mehr gepflegt, aber in seinen Einstellungen lässt sich der direkte Resolver weiterhin ändern.

## Was umstritten oder unbekannt ist

Die Hersteller wurden nicht gefragt, und das Projekt hat die Issue-Tracker der vier Apps nicht nach früheren Diskussionen über diese Voreinstellungen durchsucht; eine Antwort eines Herstellers, falls sie kommt, wird auf der Befundseite zitiert. Nicht geprüft: was jede App auf einem Telefon an diese Resolver schickt, abgesehen von der im Labor beobachteten Verbindung von NekoBox; wie der Kern von FlClash und Clash Mi zwischen den Servern einer Liste wählt und welche anderen Namen er auf dem Telefon auflöst; andere Versionen; und Forks dieser Apps.

## Quellen

- Datapavan, [v2rayNG, NekoBox, FlClash and Clash Mi: default resolvers run by Alibaba and Tencent](https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md), 19. Dezember 2026.
- v2rayNG auf GitHub, [AppConfig.kt, Zeile 158, in Commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158).
- NekoBox auf GitHub, [DataStore.kt, Zeile 117, in Commit 5768494](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/database/DataStore.kt#L117).
- FlClash auf GitHub, [clash_config.dart, Zeilen 22 bis 33, in Commit 75e06da](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L22-L33).
- Clash Mi auf GitHub, [clash_setting_manager.dart, Zeilen 178 bis 225, in Commit f97cecd](https://github.com/KaringX/clashmi/blob/f97cecd716e975245c5945cb61d29ed92b17c31d/lib/app/modules/clash_setting_manager.dart#L178-L225).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19. Dezember 2026.
