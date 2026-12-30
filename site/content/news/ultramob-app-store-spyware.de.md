---
title: "UltraMob, als Handy-Support getarnte Spyware, war sechs Monate lang im App Store von Apple"
date: 2026-11-30
categories: ["spyware", "malware"]
params:
  head: "UltraMob: Spyware war sechs Monate im App Store"
  source: "Osservatorio Nessuno"
  link: "https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html"
  what: "MySupport, eine iPhone-App, die 2026 rund sechs Monate lang im App Store von Apple stand, war kommerzielle Spyware, wie die italienische Digitalrechtsgruppe Osservatorio Nessuno am 30. November berichtete. Die Gruppe nannte die Spyware UltraMob und schreibt sie dem italienischen Unternehmen Robco SpA zu. War die iPhone-App mit einem Code aktiviert, konnte sie Ton aufnehmen, den Standort des Telefons verfolgen und Kontakte und Fotos kopieren. Eine Android-Version, die mehr konnte, wurde auf Kopien der Supportseiten von Mobilfunkanbietern in Italien angeboten. Auch Seiten, die ein Krankenhaus und eine Lotterie nachahmten, drängten dazu, die Spyware zu installieren."
  why: "Keine der beiden Versionen kam von selbst auf ein Telefon: Jemand musste sie installieren und ihr die verlangten Zugriffe geben. Das Warnzeichen ist also die Aufforderung selbst. Vorsicht bei einer Supportseite oder einem Anrufer, die dazu auffordern, eine App von außerhalb des Stores zu installieren, Play Protect auszuschalten, den Zugriff auf die Bedienungshilfen einzuschalten, einen Kurzbefehl auszuführen oder einen Code einzugeben. Die iPhone-App zeigt außerdem, dass ein Platz im offiziellen Store nicht beweist, dass eine App sicher ist."
  disputed: "Die Zuschreibung an Robco stammt von den Forschern selbst; sie stützt sich auf gemeinsam genutzte Server, übereinstimmende Namen und Unternehmensregister. Security Affairs berichtet, dass Robco und ein verbundenes Unternehmen, Makrovision, auf Nachrichten nicht reagierten; eine Antwort eines der beiden fand sich in den Quellen nicht. Apple erklärte, es habe die App entfernt, weil versteckter Code entgegen seinen Regeln Daten der Nutzer sammelte. Security Affairs berichtet außerdem, dass die Forscher keine infizierten Opfer fanden, und die Quellen sagen nicht, wer die Spyware eingesetzt hat."
---

## Hintergrund

Osservatorio Nessuno, eine gemeinnützige Organisation, die von Ehrenamtlichen getragen wird, nennt UltraMob Low-Cost-Spyware. Solche Spyware bricht nicht über Lücken ein, die noch niemand kennt. Sie setzt auf eine Geschichte, die Menschen dazu bringt, sie zu installieren und ihre Zugriffe zu erlauben. Im April 2026 beschrieb die Gruppe ein anderes Beispiel aus Italien, Morpheus, das mit einem anderen Unternehmen in Verbindung gebracht wurde.

## Was geschah

Die Gruppe begann ihre Untersuchung im Februar 2026. Apple wurde am 1. Oktober über einen Partner erstmals kontaktiert und entfernte MySupport nach der Zeitleiste der Gruppe am 7. Oktober. Der Bericht erschien am 30. November 2026.

**Auf dem iPhone** gab sich MySupport als Werkzeug zum Prüfen der Netzabdeckung aus. Bei einem Audiotest sollte man Zahlen nachsprechen, und so bekam die App das Mikrofon. Funktionen zum Entfernen doppelter Kontakte und Bilder verschafften ihr die Kontakte und die Fotomediathek. Die Überwachung begann erst, wenn die Person einen Kurzbefehl (eine Automation für Apples App „Kurzbefehle“) ausgeführt und einen Code für eine „Pro“-Version eingegeben hatte. Die Forscher glauben, dass den Code nur ausgewählte Personen bekamen, vielleicht per Anruf oder SMS. Die letzte Version vom 30. September konnte über eine bereits öffentlich bekannte Lücke auch WhatsApp-Chats lesen. Das funktionierte unter iOS 26.0 bis 26.6.1 und in einer Beta von iOS 27.0; Apple hat die Lücke inzwischen geschlossen.

**Unter Android** boten die kopierten Supportseiten eine App namens Smart Scan an. In mindestens einem Fall, berichtet The Hacker News, forderte die Anleitung dazu auf, Google Play Protect auszuschalten, Apps aus unbekannten Quellen zuzulassen und den Zugriff auf die Bedienungshilfen zu gewähren. Mit diesem Zugriff gab sich die App hinter einem falschen Wartebildschirm selbst weitere Berechtigungen. Danach konnte sie:

- Ton und Bildschirm aufzeichnen und Fotos machen;
- Chats in WhatsApp, Telegram und Facebook Messenger lesen, wenn sie geöffnet wurden;
- den Browserverlauf und Gmail-Benachrichtigungen sammeln;
- ihr App-Symbol verbergen, den Namen „Impostazioni“ (italienisch für „Einstellungen“) verwenden und Versuche blockieren, sie zu entfernen.

## Wer betroffen ist

Die Seiten ahmten die Mobilfunkanbieter Very Mobile, TIM, Vodafone, WindTre, Lyca Mobile und Kena Mobile nach, die Seite für Krankenunterlagen des Krankenhauses Istituto Ortopedico Rizzoli und das Lotto-Spiel. Der Bericht beschreibt diese Namen als nachgeahmt, nicht als beteiligt. Die Seiten gab es nur auf Italienisch, doch die Spyware unterstützt auch Telefone, die auf andere Sprachen eingestellt sind, darunter Englisch, Französisch und Arabisch.

Sensor Tower, das Downloadzahlen schätzt, sieht MySupport bei weniger als 5.000. Das zeigt nicht, wie viele Menschen die Spyware aktiviert haben.

## Was man tun kann

Allen, die ein Ziel gewesen sein könnten, empfiehlt der Bericht diese Prüfungen:

- Zurückdenken: Hat jemand nach einer Nachricht, einem Anruf oder einem Netzausfall dazu aufgefordert, Software zu installieren, einen Link zu öffnen, einen Kurzbefehl auszuführen oder einen Aktivierungscode einzugeben?
- In WhatsApp, Signal und Telegram die Liste der verknüpften Geräte oder aktiven Sitzungen ansehen. Alles beenden, was man nicht erkennt, und PIN oder Passwort der App ändern.
- Im Google-Konto Geräte abmelden, die man nicht erkennt, und die Bestätigung in zwei Schritten einschalten.
- Unter Android die Einstellungen öffnen, dann „Bedienungshilfen“, und nachsehen, welche heruntergeladenen Apps dort eingeschaltet sind.
- Auf einem iPhone in der App „Kurzbefehle“ nach Kurzbefehlen suchen, die man nicht selbst erstellt hat. Unter „Einstellungen“, „Datenschutz & Sicherheit“ nachsehen, welche Apps Mikrofon, Kontakte, Fotos und Standort nutzen dürfen.
- Beim Akkuverbrauch auf unbekannte Apps weit oben in der Liste achten, auch auf solche, die wie ein Teil des Systems aussehen.

Wenn etwas nicht stimmt, sollte man sich an Osservatorio Nessuno oder an eine Hilfsorganisation wenden, der man vertraut, und die App möglichst nicht vorher löschen: Das hilft der Analyse.

## Was umstritten oder unbekannt ist

Die Forscher glauben, dass MKV Srls, der im Store genannte Anbieter, ein inzwischen aufgelöstes Unternehmen war, das die Namen der eigentlichen Unternehmen verdecken sollte. Ein anderes Unternehmen mit demselben Namen ist aktiv; dieses meinen die Forscher nicht. Sie konnten nur ein Android-Exemplar untersuchen, das im Stil von Very Mobile, und sind fest davon überzeugt, dass die anderen Seiten dieselbe Spyware nutzten. Bei den Daten unterscheiden sich die Quellen: Laut The Hacker News, das sich auf Sensor Tower beruft, erschien MySupport am 31. März 2026, während die älteste Version in der Liste der Forscher vom 2. April stammt; Security Affairs merkt an, dass 404 Media die Entfernung aus dem App Store auf Ende September datiert, nicht auf den 7. Oktober.

## Quellen

- Osservatorio Nessuno, [UltraMob: Android and iOS Spyware framework](https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/), 30. November 2026.
- The Hacker News, [Commercial iPhone Spyware UltraMob Went Undetected on Apple's App Store for Six Months](https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html), 5. Dezember 2026.
- Security Affairs, [UltraMob: Italian Spyware That Got Onto Apple's App Store](https://securityaffairs.com/204381/malware/ultramob-italian-spyware-that-got-onto-apples-app-store.html), 1. Dezember 2026.
