---
title: "Citizen Lab findet einen Zero-Click-Exploit für WeChat unter Android, den Candiru offenbar hergestellt hat; behoben in 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab berichtete am 17. Dezember, dass das Spyware-Unternehmen Candiru offenbar einen Exploit hergestellt hat, der Code in WeChat für Android mit den vollen Rechten der App ausführte. Eine präparierte Profilbild-URL und eine Freundschaftsanfrage lösten zwei Fehler auf den Servern von WeChat und vier in der App aus, einer davon in einer veralteten Kopie der Bibliothek SQLCipher; das Opfer musste WeChat nur öffnen oder wieder zu der App wechseln. Citizen Lab fand die Konsole des Exploits und seine Protokolle auf einem Server, der allem Anschein nach von Candiru betrieben wurde. Die Protokolle zeigten, dass der Exploit auf Nummern in Israel, Finnland, China und Jemen abgefeuert wurde, doch Citizen Lab schätzt, dass der Server wahrscheinlich nicht von einem Kunden von Candiru genutzt wurde und womöglich der Entwicklung, Tests oder Produktvorführungen diente."
  why: "Citizen Lab informierte Tencent am 1. Oktober und vergewisserte sich, dass die Kette bis zum 10. Oktober auf den Servern von WeChat blockiert war. Citizen Lab fand die App auch bei Installation über Google Play angreifbar. Die Korrekturen in der App kamen zuerst in einer erneut veröffentlichten Ausgabe von 8.0.79, dann in 8.0.80 und späteren Versionen. Citizen Lab ruft dazu auf, die neuesten Updates zu installieren; The Hacker News rät zu prüfen, ob 8.0.80 oder neuer installiert ist, denn allein die Angabe 8.0.79 zeigt nicht, welcher Build auf einem Telefon läuft. Die Freundschaftsanfrage zu ignorieren oder abzulehnen schützte nicht."
  disputed: "Tencent sagte laut The Hacker News gegenüber WIRED, die Auswirkungen seien begrenzt gewesen, eine vollständige Korrektur sei umgesetzt und Nutzer müssten nichts tun; Zahlen nannte das Unternehmen nicht. Weder die Protokolle noch der Bericht von Citizen Lab zeigen, dass ein Telefon infiziert wurde, und ob ein Kunde den Exploit je gegen echte Menschen eingesetzt hat, ist nicht bekannt. Integrity Partners, das 2025 die Vermögenswerte von Candiru kaufte, antwortete WIRED nicht."
---
