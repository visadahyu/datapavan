---
title: "Bei Google Play waren 215 schädliche Apps mit rund 10 Millionen Installationen, berichtet Zscaler"
date: 2026-12-17
categories: ["malware"]
params:
  head: "Google Play hatte 215 schädliche Apps, berichtet Zscaler"
  source: "Zscaler ThreatLabz"
  link: "https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/"
  what: "Forscher des Sicherheitsunternehmens Zscaler fanden bei Google Play 215 schädliche Apps, die zwischen Juli 2025 und Juni 2026 zusammen rund 10 Millionen Mal installiert wurden, und meldeten sie Google, wie das Unternehmen am 17. Dezember mitteilte. Die meisten waren Adware oder Varianten der Malware-Familie Joker. In einigen Fällen veröffentlichten die Betreiber von Anatsa, einer Banking-Malware, zuerst eine harmlose App und machten sie später mit einem Update schädlich. Der Bericht beschreibt auch Angreifer, die KI ausprobieren: um Malware zu schreiben, um die Webseiten zu bauen, die sie anbieten, und um zu ermitteln, was auf einem infizierten Telefon zu tun ist."
  why: "Ein Eintrag im offiziellen Store beweist nicht, dass eine App sicher ist, und eine App, die bei der Installation harmlos war, kann sich mit einem Update ändern. Der Bericht nennt keine der 215 Apps, das eigene Telefon lässt sich also nicht damit abgleichen. Prüfen lässt sich, welche Zugriffe die eigenen Apps haben. Zu den riskanten zählt der Bericht den Zugriff auf die Bedienungshilfen, das Lesen von Benachrichtigungen, SMS, das Einblenden über anderen Apps und das Installieren anderer Apps."
  disputed: "Zscaler verkauft Sicherheitsprodukte an Organisationen, und seine Zahlen zu blockierter Malware stammen aus dem eigenen Cloud-Dienst, nicht von allen Android-Telefonen. Eine Antwort von Google auf diesen Bericht fand sich in den Quellen nicht. Die KI-Fälle sind frühe Fälle: Der Bericht selbst spricht von Experimenten, und sein Befund zur Malware BTMOB beruht auf einem einzigen Exemplar."
---

## Hintergrund

ThreatLabz ist das Forschungsteam von Zscaler. Sein Bericht vom November 2025 zählte 239 schädliche Apps bei Google Play. Der neue Bericht enthält zwei verschiedene Zahlenreihen. Die eine ist die Zählung der Apps bei Google Play von Juli 2025 bis Juni 2026. Die andere ist der Datenverkehr, den Zscaler von September 2025 bis August 2026 für seine Kunden blockierte.

In diesem Datenverkehr ging blockierte Android-Malware gegenüber dem Vorjahr um 26,1 % auf knapp 22 Millionen Transaktionen zurück. Aktivität im Zusammenhang mit Finanzbetrug nahm um 176,5 % zu.

## Was geschah

Bei Google Play fand der Bericht:

- **Joker,** 45,1 % der Bedrohungen. Die Betreiber veröffentlichen viele Apps über Entwicklerkonten, die sie sich beschafft haben. Einige Varianten enthielten versteckten Code, der Anmeldecodes abgreift. Viele Joker-Apps wurden schneller entfernt als in früheren Jahren.
- **Adware,** 39,5 %, aber mit den meisten Installationen: über 6 Millionen.
- **Als FakeApp eingestufte Apps** mit über 1,4 Millionen Installationen.
- **Anatsa** mit rund 1 Million Installationen bei relativ wenigen Apps. In einigen Fällen konnte die erste Version nicht auf das Internet zugreifen. Ein Update ergänzte diese Berechtigung, und danach konnte die App ihren schädlichen Teil herunterladen.

Von den 215 Apps standen 62,3 % in der Kategorie Tools. Andere waren unter Personalisierung, Fotografie und Kommunikation eingeordnet.

Der Bericht nennt vier Beispiele für den Einsatz von KI:

- Ein Exemplar von BTMOB, einer Malware zur Fernsteuerung, die an Kriminelle vermietet wird, fragte bei einem Server ab, welche KI-Modelle und Werkzeuge zur Gerätesteuerung verfügbar waren. ThreatLabz deutet das so, dass die Entwickler die Idee erkunden.
- Gangsta RAT, in Lateinamerika über Apps verbreitet, die sich als Bank- und Betrugsschutzdienste ausgaben, wurde offenbar zum Teil mit KI-Programmierwerkzeugen geschrieben.
- Hunderte mit KI-Werkzeugen erstellte Webseiten, von falschen Wettangeboten bis zu Banking-Malware, boten Android-Apps zum Herunterladen an.
- PromptSpy, das ESET im Februar 2026 beschrieb, schickt eine Beschreibung des Bildschirms an Gemini von Google und folgt dessen Anweisungen, damit es nicht geschlossen wird. ESET hatte es auf den Geräten seiner Nutzer nicht gesehen und sagte, es könnte nur ein Machbarkeitsnachweis sein. Einen echten Einsatz schloss ESET aber nicht aus: Es fand eine Website, die die Malware wahrscheinlich angeboten hatte, und die Kampagne scheint vor allem auf Menschen in Argentinien zu zielen.

## Wer betroffen ist

Der Bericht handelt von Android, sowohl von Apps aus Google Play als auch von Apps, die über Webseiten installiert werden. Auf die Vereinigten Staaten (30,4 %) und Indien (24,8 %) entfällt zusammen mehr als die Hälfte der von Zscaler beobachteten Malware-Aktivität, danach folgt Mexiko. Diese Anteile beschreiben den Datenverkehr, den Zscaler sieht, nicht das Risiko jedes einzelnen Android-Nutzers in einem Land.

## Was man tun kann

Die Ratschläge von Zscaler richten sich an Organisationen. Auf das Telefon einer einzelnen Person übertragen heißt das:

- In den Einstellungen von Android nachsehen, welche Apps Zugriff auf die Bedienungshilfen haben, Benachrichtigungen lesen, über anderen Apps einblenden oder andere Apps installieren dürfen und welche die SMS-Berechtigung haben. Entziehen, wo die App das nicht braucht.
- Genau hinsehen, wenn eine bereits installierte App nach einem Update einen dieser Zugriffe verlangt.
- Keine Apps über Links in SMS, WhatsApp- oder Telegram-Nachrichten, aus Werbung oder von unbekannten Websites installieren.
- Vorsicht bei einer Seite, die vorgibt, welche Android-Einstellungen nach einem Download zu ändern sind, und bei Nachrichten über Bonuspunkte, Bankwarnungen, Erstattungen oder Steuern, die zum Handeln drängen.

ESET ergänzt, dass Google Play Protect, auf Geräten mit Google-Play-Diensten standardmäßig aktiv, vor den bekannten Versionen von PromptSpy schützt.

## Was umstritten oder unbekannt ist

Der Bericht sagt nicht, ob alle 215 Apps entfernt wurden. Die Zahl der Installationen zeigt nicht, wie viele Menschen geschädigt wurden.

## Quellen

- Zscaler ThreatLabz, [ThreatLabz 2026 Mobile Report: How AI Is Reshaping Android Malware](https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware), 17. Dezember 2026.
- Help Net Security, [Cybercriminals find new ways to weaponize AI in Android malware](https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/), 24. Dezember 2026.
- ESET, [PromptSpy ushers in the era of Android threats using GenAI](https://www.welivesecurity.com/en/eset-research/promptspy-ushers-in-era-android-threats-using-genai/), 19. Februar 2026.
- Zscaler ThreatLabz, [Industry Attacks Surge, Mobile Malware Spreads: The ThreatLabz 2025 Mobile, IoT & OT Report](https://www.zscaler.com/blogs/security-research/industry-attacks-surge-mobile-malware-spreads-threatlabz-2025-mobile-iot-ot), 5. November 2025.
