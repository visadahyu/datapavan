---
title: "Govee Home: Ein Schlüssel konnte jedes Konto öffnen"
date: 2026-12-17
categories: ["data", "flaws"]
params:
  source: "Sammy Azdoufal"
  link: "https://github.com/xn0tsa/make-yourself-at-home"
  source2: "The Verge"
  link2: "https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks"
  what: "Jede Kopie von Govee Home, der Android-App für Govees smarte Lampen und Haushaltsgeräte, enthielt denselben geheimen Schlüssel, und damit konnten Fremde im Namen jedes Nutzers handeln, wie der Forscher Sammy Azdoufal am 17. Dezember berichtete. Er zählte 14,8 Millionen Konten mit 37,6 Millionen Geräten, darunter Heizgeräte und Wasserkocher, und gespeicherte Koordinaten des Zuhauses für 399.025 Konten. Unabhängig davon ließ sich der vierstellige Code zum Zurücksetzen eines Passworts unbegrenzt oft raten. Govee schloss beide Lücken auf seinen Servern, laut den CVE-Einträgen am 5. und am 16. November, und sagt, es habe keine Hinweise auf Missbrauch gefunden."
  why: "Eine App ist in den Händen aller; ein Geheimnis, das in jeder Kopie gleich ist, ist also keines. Dahinter lagen mehr als Lampen: Eine Zeitsteuerung, die das Licht bei Sonnenuntergang einschaltet, hatte laut Azdoufal auf etwa einen Meter genau gespeichert, wo das Zuhause ist. Nicht ein Update der App hat die beiden Lücken behoben, denn die Korrektur erfolgte auf dem Server. Sie macht nicht rückgängig, was Fremde zuvor in einem Konto hinterlassen haben könnten, etwa einen geteilten Zugriff auf ein Gerät."
  disputed: "Die Zahlen stammen vom Forscher selbst. Er schreibt, Govees Übersicht habe am 14. Dezember alle Befunde als behoben geführt und er habe zwei der Korrekturen selbst geprüft. Govee sagte The Verge, die Arbeit an den übrigen Befunden gehe weiter und die Korrekturen sollten bis Ende des ersten Quartals 2027 vollständig umgesetzt sein."
---

## Hintergrund

Govee ist eine Marke des chinesischen Unternehmens Shenzhen Intellirocks. Sie verkauft smarte Lampen und unter dem Namen GoveeLife Haushaltsgeräte wie Heizgeräte, Wasserkocher und Luftbefeuchter. Alle werden aus einer App über einen Cloud-Dienst gesteuert.

Wenn sich jemand anmeldet, gibt der Server der App einen signierten Ausweis, ein sogenanntes Token, den die App dann bei jeder Anfrage vorzeigt. Die Signatur beweist nur dann etwas, wenn der Schlüssel, mit dem sie erstellt wird, auf dem Server bleibt.

## Was geschah

**Der Schlüssel.** Azdoufal fand den Signaturschlüssel in der App, für alle Nutzer denselben. Damit, schreibt er, konnte jeder einen gültigen Ausweis für ein beliebiges Konto erstellen, die Namen seiner Geräte, seine WLAN-Netze und seine Raumaufteilung lesen und die Geräte steuern.

**Der Code zum Zurücksetzen.** Um ein Passwort zurückzusetzen, verlangte die App einen vierstelligen Code, der per E-Mail kam. Azdoufal gab bei seinem eigenen Konto 9.801 falsche Codes ein und wurde nie gesperrt. Um es zu versuchen, genügte es, die E-Mail-Adresse einer Person zu kennen.

**Die Tests.** Zwei Redaktionsmitglieder von The Verge waren einverstanden, dass er es an ihren Geräten versuchte. Von Spanien aus schrieb er Wörter auf die Lampen bei der einen Person, schaltete einen leeren Wasserkocher ein und öffnete über eine Zeitschaltuhr an einem Gartenhahn das Wasser. The Verge schreibt, dass sie keine Nachricht erhielten, als ihre Geräte mit seinem Konto geteilt wurden.

Er schrieb Govee erstmals am 3. Oktober und schickte den vollständigen Bericht am 2. November. Die gefälschten Ausweise funktionierten ab dem 5. November nicht mehr. Govee zahlte ihm eine Prämie von 26.900 US-Dollar.

## Wer betroffen ist

Menschen mit einem Konto bei Govee Home. Der CVE-Eintrag nennt die Android-App bis Version 7.6.21, sagt aber, dass sich eine Sitzung für jedes Konto fälschen ließ.

Nach Azdoufals Zählung gehören zu den Geräten 7,97 Millionen smarte Glühlampen, 1,55 Millionen smarte Steckdosen, 282.680 Heizgeräte und 82.550 Wasserkocher.

## Was man tun kann

Für die beiden genannten Korrekturen muss nichts installiert werden. Azdoufal rät, zu prüfen, was zurückgeblieben sein könnte:

- Bei jedem Gerät die Einstellungen zum Teilen öffnen und unbekannte Konten entfernen. Wer Zugriff durch Teilen hat, kann das Gerät steuern.
- Automatisierungen und Szenen löschen, die man nicht selbst angelegt hat.
- Die Verknüpfung mit Alexa, Google und IFTTT aufheben, wenn man sie nicht nutzt.
- Für das Govee-Konto eine E-Mail-Adresse verwenden, die sonst nirgends verwendet wird.
- Bei einer Bewässerungsuhr von Govee die Zeitpläne prüfen und mit wem sie geteilt ist.
- Einen Wasserkocher von GoveeLife nicht leer, eingesteckt und verbunden lassen, wenn niemand da ist. Vor dem Verlassen des Hauses den Stecker ziehen.

Malwarebytes rät außerdem zu einem eigenen Passwort für das Konto und dazu, den genauen Standort für Smart-Home-Apps auszuschalten, wenn die Zeitpläne auch ohne ihn funktionieren.

## Was umstritten oder unbekannt ist

Um das Ausmaß zu messen, durchsuchte Azdoufal das gesamte Kontenverzeichnis. Er sagt, er habe das langsam getan und nicht, um die Daten zu nutzen. Govee sagt, es habe keine Hinweise gefunden, dass die Lücken ausgenutzt oder Kundendaten unbefugt abgerufen wurden. Den Schlüssel in der App nennt es ein Versehen in seinem Entwicklungsprozess.

Offen ist die Frage des Wasserkochers. In Azdoufals Test blieb ein leerer Wasserkocher in 8 von 18 Durchläufen länger als 90 Sekunden eingeschaltet, bis er ihn ausschaltete. Govee konnte das nicht nachstellen und hat eine andere Erklärung, die er nicht ausschließt. Seit dem 19. November, schreibt er, begrenzt Govee wiederholtes Einschalten aus der Ferne und hat die Sperre des Wasserkochers nach dem Trockenkochen von 30 Sekunden auf eine Stunde verlängert.

## Quellen

- Sammy Azdoufal, [Make Yourself At Home](https://github.com/xn0tsa/make-yourself-at-home), 17. Dezember 2026, mit [der Liste der Befunde](https://github.com/xn0tsa/make-yourself-at-home/blob/main/FINDINGS.md).
- The Verge, [Your Govee smart Christmas lights could have given a hacker your home address](https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks), 17. Dezember 2026.
- NVD, [CVE-2026-127225](https://nvd.nist.gov/vuln/detail/CVE-2026-127225), 17. Dezember 2026.
- NVD, [CVE-2026-127226](https://nvd.nist.gov/vuln/detail/CVE-2026-127226), 17. Dezember 2026.
- Malwarebytes, [A not-so-secret key exposed every Govee smart device on the planet](https://www.malwarebytes.com/blog/bugs/2026/12/a-not-so-secret-key-exposed-every-govee-smart-device-on-the-planet), 18. Dezember 2026.
