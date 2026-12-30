---
title: "Mit Plattform-Signaturschlüsseln von Telefonherstellern signierte Android-Schadsoftware entdeckt"
date: 2022-12-01
categories: ["malware", "flaws"]
params:
  head: "Android-Malware, signiert mit Schlüsseln von Herstellern"
  source: "BleepingComputer (on Google's Android partner report)"
  link: "https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/"
  source2: "The Register"
  link2: "https://www.theregister.com/2022/12/05/compromised_android_keys/"
  what: "Das Android-Sicherheitsteam von Google listete zehn Schadsoftware-Proben auf, die mit geleakten Plattformschlüsseln signiert waren, also den Schlüsseln, die einer App Zugriff auf Systemebene geben können. Unter den identifizierten Schlüsseln waren die von Samsung, LG, Revoview und MediaTek; die Inhaber einiger anderer wurden nicht identifiziert."
  why: "Eine mit einem solchen Schlüssel signierte App kann dieselben Rechte anfordern wie das System, mit weitreichendem Zugriff auf Daten auf dem Telefon."
  disputed: "Google erklärte, die Telefonhersteller hätten zum Schutz der Nutzer gehandelt und es sehe keine Anzeichen dieser Schadsoftware bei Google Play. Damaligen Berichten zufolge wurden einige der geleakten Schlüssel noch zum Signieren von Apps verwendet."
---

## Hintergrund

Jeder Hersteller von Android-Telefonen signiert den Kern seines Systems mit einem eigenen Schlüssel, seinem Plattformzertifikat. Die Warnung von Google erklärt, dass dieses Zertifikat die App „android“ im Systemabbild signiert, die mit einer hochprivilegierten Benutzer-ID, android.uid.system, läuft und Systemberechtigungen hat, darunter Berechtigungen für den Zugriff auf Nutzerdaten. Jede andere App, die mit demselben Zertifikat signiert ist, kann verlangen, mit derselben ID zu laufen, und so dieselbe Zugriffsstufe erhalten. BleepingComputer ergänzt, dass zu diesen Rechten das Verwalten laufender Anrufe, das Installieren oder Löschen von Apps und das Sammeln von Informationen über das Gerät gehören.

## Was geschah

Łukasz Siewierski, Reverse Engineer im Android-Sicherheitsteam von Google, fand Schadsoftware, die mit Plattformzertifikaten mehrerer Android-Gerätehersteller signiert war. Sein Bericht, eingereicht im Issue-Tracker der Android Partner Vulnerability Initiative und bis zum 1. Dezember 2022 öffentlich, listete zehn Schadsoftware-Proben mit ihren SHA-256-Hashes und den Zertifikaten auf, mit denen sie signiert waren.

Durch eine Suche nach den Hashes bei VirusTotal stellte BleepingComputer fest, dass einige der Zertifikate Samsung Electronics, LG Electronics, Revoview und MediaTek gehörten. Die Inhaber der übrigen ließen sich nicht ermitteln. Sicherheitsfirmen bei VirusTotal erkannten die Proben als werbeeinblendende Trojaner, Infostealer, Metasploit und Dropper, die weitere Schadsoftware installieren können. BleepingComputer veröffentlichte die Paketnamen der zehn Proben.

Der Bericht von Google forderte jeden betroffenen Hersteller auf, das Zertifikat durch einen neuen Satz Schlüssel zu ersetzen, zu untersuchen, wie es abgeflossen war, und so wenige Apps wie möglich mit dem Plattformzertifikat zu signieren, damit ein Austausch bei einer Wiederholung weniger aufwendig wäre.

## Wer betroffen ist

Der Bericht betrifft Android-Geräte, deren Hersteller-Plattformzertifikate unter den zehn waren. Die Quellen sagen nicht, welche Gerätemodelle, wie viele Telefone oder wo die Proben gefunden wurden: in einem App-Store, auf Websites Dritter oder bei gezielten Angriffen. Google sagte beiden Medien, es gebe keinen Hinweis darauf, dass die Schadsoftware bei Google Play ist oder war.

## Was man tun kann

Google riet Nutzern, sicherzustellen, dass sie die neueste Android-Version verwenden. Das Unternehmen erklärte, die Telefonhersteller hätten Schutzmaßnahmen für ihre Nutzer getroffen, seine Build Test Suite, die Systemabbilder prüft, erkenne die kompromittierten Schlüssel und Google Play Protect erkenne die Schadsoftware. Der von The Register zitierte Mishaal Rahman warnte, dass man einer App nicht trauen könne, wirklich vom Hersteller zu stammen, wenn dessen Plattformzertifikat abgeflossen ist, und riet davon ab, solche Apps von Websites Dritter zu installieren, außerhalb von Google Play oder dem vertrauenswürdigen Store des Herstellers selbst.

## Was umstritten oder unbekannt ist

Wie die Zertifikate dazu kamen, Schadsoftware zu signieren, ist nicht bekannt: BleepingComputer schrieb, es gebe keine Informationen darüber, ob Angreifer sie gestohlen oder jemand mit autorisiertem Zugang die Apps signiert habe. Google erklärte, alle betroffenen Parteien seien informiert worden und hätten Schritte unternommen, um die Folgen für Nutzer zu begrenzen. BleepingComputer stellte jedoch fest, dass zumindest das abgeflossene Zertifikat von Samsung weiterhin zum Signieren von Apps verwendet wurde, und The Register berichtete, dass einige der abgeflossenen Zertifikate noch am 1. Dezember zum Signieren im Einsatz waren.

## Quellen

- BleepingComputer, [Samsung, LG, Mediatek certificates compromised to sign Android malware](https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/), 1. Dezember 2022.
- The Register, [Google warns stolen Android keys used to sign info-stealing malware](https://www.theregister.com/2022/12/05/compromised_android_keys/), 5. Dezember 2022.
