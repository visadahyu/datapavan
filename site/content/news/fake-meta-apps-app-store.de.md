---
title: "Falsche iPhone-Apps Meta Muse und Ads Manager zielten auf Facebook-Konten"
date: 2026-12-17
categories: ["malware", "data"]
params:
  head: "Falsche Apps Meta Muse und Ads Manager im App Store"
  source: "Hussein Saleh"
  link: "https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/"
  source2: "Fox News"
  link2: "https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts"
  what: "Apps im App Store von Apple, die sich als Metas Assistent Muse oder als Ads Manager ausgaben, waren darauf ausgelegt, Facebook-Konten zu übernehmen, wie der unabhängige Forscher Hussein Saleh am 1. und 17. Dezember berichtete. Er stellte fest, dass sie Apples Prüfung als harmlose Werkzeuge bestanden und ein Server danach eine Facebook-Anmeldung in ihnen einschaltete. Die Anmeldeseite war die echte von Facebook, geöffnet im eigenen Browserfenster der App, wo die App die angemeldete Sitzung auslesen kann. Mehrere kauften Werbung, die sie in der Suche des Stores über Metas eigene Apps setzte. Apple bestätigte, dass es die 19 Apps vom November entfernt hat und dass neun von ihnen ihre Funktionsweise nach der Zulassung ändern konnten."
  why: "Die Zwei-Faktor-Authentifizierung hilft hier nicht: Die Person meldet sich beim echten Facebook an, und die Sitzung wird danach abgegriffen. Aus demselben Grund reicht es laut Saleh womöglich nicht, nur das Passwort zu ändern; auch die anderen Sitzungen müssen abgemeldet werden. Eine App, die Apple aus dem Store entfernt, kann noch auf einem Telefon sein. Der Fall zeigt außerdem, dass ein Platz im offiziellen Store, selbst ganz oben in der Suche, nicht beweist, dass eine App von dem Unternehmen stammt, dessen Namen sie nennt."
  disputed: "Saleh untersuchte drei der 19 Apps vom November; die anderen zählt er dazu, weil sie dem Muster entsprechen. Bei einer Muse-App war die Anmeldung schon ausgeliefert, aber noch ausgeschaltet, als er sie aufzeichnete, und das verschlüsselte Feld, in dem er das Ziel der Sitzung vermutet, konnte er nicht öffnen. Dass diese App die Sitzung weiterschickt, schließt er aus den früheren Apps. Eine Antwort von Apple zu den Muse-Apps fand sich nicht, und wie viele Konten übernommen wurden, ist nicht bekannt."
---

## Hintergrund

Apple prüft Apps, bevor sie in den App Store kommen. Saleh sagt, er habe diese Methode erstmals am 19. Juli 2025 an Apple gemeldet. Die damaligen Apps öffneten sich als Notizblock, Karte oder Wallet und zeigten später eine Facebook-Anmeldung. Bei einer davon meldete er sich mit einem Testkonto von Meta an. Innerhalb von zwei bis vier Stunden hatte das Konto sein Werbekonto und sein Business-Portfolio verloren, und es erschienen Beiträge darauf, die er nicht geschrieben hatte. Nach seiner Darstellung entfernte Apple die Apps, schloss seine Meldung aber mit der Begründung, sie falle nicht in die Zuständigkeit seines Teams für Produktsicherheit.

Meta startete Muse, seinen persönlichen KI-Agenten, am 8. September 2026. Damit gab es für solche Apps einen neuen Namen zum Nachahmen.

## Was geschah

**Im November** wurden zwischen dem 18. und dem 30. November 19 Apps zugelassen, die wie Meta Ads Manager oder Meta Business Suite aussahen, jede unter einem anderen Entwicklerkonto. Am 30. November und am 1. Dezember belegten nacheinander zwei von ihnen bei der Suche nach „ads manager“ den bezahlten Platz über Metas eigenen Apps. In einem Test funktionierte eine App im Flugmodus als Business-Werkzeug und wurde Sekunden nach dem Herstellen der Verbindung zu „Meta Ads Manager“, ohne Update. In den drei Apps, die er untersuchte, fand Saleh die Namen der Sitzungs-Cookies von Facebook, der kleinen Dateien, die eine Person angemeldet halten, sowie Funktionen zum Auslesen von Cookies und zum Hochladen von Daten. Seinen Bericht veröffentlichte er am 1. Dezember, und bis zum 2. Dezember waren alle 19 verschwunden.

**Im Dezember** kopierten neue Apps das Logo von Muse oder von Business Suite. Salehs Aufzeichnung einer davon, Muse Agent - Advertisers, zeigt, wie ein Server ihr bei jedem Start einen vollständigen Facebook-Anmeldebildschirm übergibt, mit einem Schalter, der auf „aus“ steht. Eine andere, Agen AI – Profit Tracker, filmte er dabei, wie sie sich ohne Update in „Meta Agen AI“ mit einer Facebook-Anmeldung verwandelte. Die Seiten des Servers selbst, schreibt er, beschreiben einen Dienst, bei dem sich auch andere registrieren und den sie mit eigenen Apps nutzen können. Sein Tracker führt die Apps, die er diesem Server zuordnet, als bis zum 19. Dezember entfernt.

## Wer betroffen ist

Menschen, die eine dieser Apps auf einem iPhone oder iPad installiert und sich darin bei Facebook angemeldet haben. Mit der Sitzung erreicht ein Angreifer laut Saleh alles, was das Konto verwaltet: Seiten, Werbekonten samt Budgets sowie verknüpfte Instagram- und WhatsApp-Konten.

Mit Stand vom 25. Dezember 2026 zählt sein Tracker 39 gefälschte Meta-Apps seit Juli 2025, 38 davon entfernt. Einige wenige davon nutzten nur den Namen Muse und verlangten Geld; eine Facebook-Anmeldung fand er in ihnen nicht.

## Was man tun kann

- Vor dem Anmelden im Store den Namen des Entwicklers prüfen. Metas eigene Apps werden von Meta Platforms, Inc. veröffentlicht.
- Sich nicht auf das erste Suchergebnis verlassen, wenn es als Werbung gekennzeichnet ist.
- Die Apps auf dem Telefon mit den Namen im Tracker oder in der Liste von Fox News vergleichen. Auf einem iPhone stehen sie unter „Einstellungen“, „Allgemein“, „iPhone-Speicher“.
- Wer sich über eine solche App angemeldet hat, sollte sie löschen, das Facebook-Passwort auf einem vertrauenswürdigen Gerät ändern und alle anderen Sitzungen abmelden, in der Kontenübersicht oder in den Einstellungen des Meta-Kontos, unter „Passwort und Sicherheit“, „Hier bist du aktuell angemeldet“. Saleh warnt, dass die gestohlene Sitzung dort wie die eigene Anmeldung aussehen kann.
- Wer ein Unternehmenskonto verwaltet, sollte außerdem nach unbekannten Administratoren und Partnern suchen und Zahlungsmethoden und jüngste Ausgaben prüfen.
- Die Zwei-Faktor-Authentifizierung eingeschaltet lassen, rät Fox News: Sie schützt weiterhin vor vielen anderen Angriffen.

## Was umstritten oder unbekannt ist

Apple sagte Fox News, dass neun der 19 Apps Funktionen hatten, die sie nach der Zulassung veränderten; von allen 19 sagte es das nicht. Es sagte auch, dass die Entwickler aus seinem Programm entfernt worden seien oder gerade entfernt würden. Ein Sprecher oder eine Sprecherin von Meta nannte die Leute hinter den Apps „highly adversarial“ (etwa: äußerst angriffslustig) und riet, Ads Manager nur über Metas offiziellen Store-Eintrag zu laden.

The Hacker News führt fünf Muse-Apps auf, die Facebook-Konten übernähmen. Laut Salehs Tracker verlangte eine der fünf, Muse Ai Prompt Helper: Agent, Geld für ihre Nutzung und griff keine Sitzungen ab.

Wer hinter den Apps steht, ist nicht bekannt. Saleh betont, dass die Anbieternamen im Store gekaufte, erfundene oder gestohlene Identitäten sein können; deshalb wird hier keiner genannt.

## Quellen

- Hussein Saleh, [Fake Meta Muse AI Apps Are Stealing Facebook Accounts on the App Store](https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/), 17. Dezember 2026.
- Fox News, [Apple removes 19 fake apps targeting Facebook accounts](https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts), 14. Dezember 2026.
- Hussein Saleh, [19 Fake Meta Ads Manager Apps Passed App Store Review in 12 Days. Apple Sold Two of Them Its Top Ad Slot](https://husseinsaleh.com/2026/12/01/fake-meta-ads-manager-apps-pass-app-store-review-apple-ads/), 1. Dezember 2026, aktualisiert am 2. Dezember 2026.
- Hussein Saleh, [The Fake Meta Apps Apple Keeps Approving](https://husseinsaleh.com/fake-meta-apps-tracker/), Stand vom 25. Dezember 2026.
- The Hacker News, [Five Fake Meta Muse Apps on Apple's App Store Hijack Facebook Accounts Despite 2FA](https://thehackernews.com/2026/12/five-fake-meta-muse-apps-on-apples-app.html), 19. Dezember 2026.
