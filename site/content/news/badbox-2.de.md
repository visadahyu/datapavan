---
title: "FBI warnt vor BADBOX 2.0: Millionen Heimgeräte infiziert, manche schon vor dem Kauf"
date: 2025-06-05
categories: ["malware"]
params:
  source: "FBI Internet Crime Complaint Center"
  link: "https://www.ic3.gov/PSA/2025/PSA250605"
  source2: "Google"
  link2: "https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/"
  what: "Das FBI erklärte, Millionen Geräte wie TV-Boxen und Projektoren seien durch vor dem Verkauf eingerichtete Software oder bei der Einrichtung verlangte Apps Teil des Botnetzes BADBOX 2.0 geworden. Google, nach dessen Angaben das Botnetz über 10 Millionen nicht zertifizierte Android-Geräte infiziert hat, verklagte die Betreiber."
  why: "Solche Software kann schon vorhanden sein, bevor Sie ein Gerät auspacken, und infizierte Geräte landen in Proxy-Diensten, die Kriminelle nutzen."
  disputed: "Googles Angaben über die Betreiber sind Vorwürfe in seiner Klage."
---

## Hintergrund

BADBOX wurde erstmals 2023 entdeckt: Android-Geräte, die mit bereits aufgespielter Backdoor-Schadsoftware verkauft wurden. Die Satori-Forscher von HUMAN Security und Partner störten es, und ein Teil seiner Infrastruktur wurde im Dezember 2024 von der deutschen Regierung abgeschaltet. Am 5. März 2025 meldete HUMAN einen Nachfolger, BADBOX 2.0, den es als das größte jemals aufgedeckte Botnetz infizierter vernetzter TV-Geräte bezeichnete.

## Was geschah

HUMAN stellte fest, dass BADBOX 2.0 mit einer Backdoor auf günstigen Verbrauchergeräten beginnt, über die die Betreiber Betrugsmodule aus der Ferne laden können. Die Backdoor gelangt auf drei Wegen auf das Gerät: vorinstalliert, beim ersten Start des Geräts von einem Befehlsserver geladen oder von Nutzern aus App-Marktplätzen Dritter heruntergeladen. Die Betreiber nutzten die Geräte für Werbebetrug, über versteckte Anzeigen und versteckte Browserfenster, für Klickbetrug und als Residential Proxys, wobei sie den Zugang zur IP-Adresse eines Geräts ohne Erlaubnis seines Besitzers verkauften. HUMAN wies darauf hin, dass die Betreiber beliebigen Code auf die Geräte schicken können. Stand Januar 2025 schätzte es mehr als eine Million infizierte Geräte.

Am 5. Juni 2025 gab das Internet Crime Complaint Center des FBI eine öffentliche Warnung heraus. Es warnte, dass Kriminelle über kompromittierte Geräte wie TV-Streaming-Boxen, digitale Projektoren, nachgerüstete Infotainmentsysteme im Auto und digitale Bilderrahmen Zugang zu Heimnetzen erlangen, entweder weil das Gerät schon vor dem Kauf Schadsoftware hatte oder weil es, meist bei der Einrichtung, benötigte Apps mit Backdoors herunterlud. Das FBI erklärte, das Botnetz bestehe aus Millionen infizierter Geräte, die meisten davon in China hergestellt, und infizierte Geräte könnten Teil von Residential-Proxy-Diensten werden, die für kriminelle Aktivitäten genutzt werden.

Am 17. Juli 2025 gab Google bekannt, die Betreiber des Botnetzes vor einem Bundesgericht in New York verklagt zu haben. Google erklärte, BADBOX 2.0 habe mehr als 10 Millionen nicht zertifizierte Geräte kompromittiert, auf denen das Android Open Source Project läuft, dem die Sicherheitsschutzmaßnahmen von Google fehlen, und es habe Google Play Protect aktualisiert, damit es mit BADBOX verbundene Apps automatisch blockiert. The Register berichtete, dass die Klage 25 nicht identifizierte Personen in China nennt.

## Wer betroffen ist

Laut HUMAN handelt es sich bei den infizierten Geräten um günstigere, markenlose, nicht zertifizierte Tablets, TV-Boxen, Projektoren und ähnliche Geräte mit dem Android Open Source Project, nicht um Geräte mit Android TV OS oder von Play Protect zertifizierte Android-Geräte. Es sah mit BADBOX 2.0 verbundenen Datenverkehr aus 222 Ländern und Gebieten; mehr als ein Drittel der beobachteten infizierten Geräte stand in Brasilien, gefolgt von den USA, Mexiko, Argentinien und Kolumbien. The Register berichtet unter Berufung auf HUMAN, dass Nutzer infizierter Boxen selten erfahren, dass ihr Gerät Teil eines Botnetzes ist.

## Was man tun kann

Das FBI nennt Anzeichen, die auf ein infiziertes Gerät hindeuten können: ein Gerät, bei dem Google Play Protect ausgeschaltet werden muss, ein generisches TV-Streaming-Gerät, das als entsperrt oder als fähig zum Abspielen kostenloser Inhalte beworben wird, ein Gerät einer nicht erkennbaren Marke, ein Android-Gerät ohne Play-Protect-Zertifizierung, verdächtige App-Marktplätze und unerklärlicher Internetverkehr. Es fordert dazu auf, die Geräte im Heimnetz zu überprüfen und zu erwägen, verdächtige vom Netz zu trennen, Apps aus inoffiziellen Marktplätzen zu meiden, die kostenloses Streaming bewerben, und Software und Firmware aktuell zu halten. Google empfiehlt, wie HUMAN zitiert, zu prüfen, ob ein Gerät von Play Protect zertifiziert ist, und Play Protect eingeschaltet zu lassen.

## Was umstritten oder unbekannt ist

Das FBI weist darauf hin, dass ein einzelnes Anzeichen allein keine bösartige Aktivität beweist. Die Aussagen über die Betreiber sind Vorwürfe von Google in seiner Klage, keine gerichtlichen Feststellungen. The Register schrieb, es sei unwahrscheinlich, dass die Beklagten zur Rechenschaft gezogen würden, da sie sich in China befinden. Die Zahlen unterscheiden sich je nach Quelle und Datum: mehr als eine Million Geräte in der Schätzung von HUMAN vom Januar 2025, mehr als 10 Millionen in der Klage von Google mit Stand April 2025.

## Quellen

- FBI Internet Crime Complaint Center, [Home Internet Connected Devices Facilitate Criminal Activity (I-060525-PSA)](https://www.ic3.gov/PSA/2025/PSA250605), 5. Juni 2025.
- Google, [We're taking legal action against the BadBox 2.0 botnet](https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/), 17. Juli 2025.
- HUMAN Security, [Satori Threat Intelligence Disruption: BADBOX 2.0 Targets Consumer Devices with Multiple Fraud Schemes](https://www.humansecurity.com/learn/blog/satori-threat-intelligence-disruption-badbox-2-0/), 5. März 2025.
- The Register, [Google sues 25 alleged BadBox 2.0 botnet operators, all of whom are in China](https://www.theregister.com/2025/07/17/google_sues_25_unnamed_chinese/), 18. Juli 2025.
