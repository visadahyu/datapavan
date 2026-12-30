---
title: "Apps von Facebook, Instagram und Yandex verknüpften das Surfen im Web über einen lokalen Kanal mit den Nutzern"
date: 2025-06-03
categories: ["data"]
params:
  head: "Meta- und Yandex-Apps verknüpften Surfverhalten mit Nutzern"
  source: "Local Mess researchers (IMDEA Networks, KU Leuven, Radboud University)"
  link: "https://localmess.github.io/"
  source2: "Privacy International"
  link2: "https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model"
  what: "Forscher fanden Skripte von Meta und Yandex auf Websites, die Kennungen über die lokalen Ports des Telefons selbst an die Android-Apps der Unternehmen weitergaben und so Website-Besuche mit dem Nutzer verknüpften, selbst im Inkognito-Modus. Laut den Forschern stellten beide dies nach der Veröffentlichung im Juni 2025 ein."
  why: "Dafür war keine Android-Berechtigung nötig, daher zeigte nichts auf den Berechtigungsbildschirmen des Telefons diese Verbindung."
  disputed: "Meta erklärte, es spreche mit Google über ein mögliches Missverständnis dazu, wie die Richtlinien von Google anzuwenden sind; eine weitere Erklärung gab es nicht. In den gelesenen Quellen fand sich keine öffentliche Antwort von Yandex."
---

## Hintergrund

Websites binden oft Tracking-Skripte großer Unternehmen ein, etwa Meta Pixel und Yandex Metrica, um Besuche und Anzeigen zu messen. Für sich genommen sehen diese Skripte einen Browser, keine bekannte Person: Das Cookie _fbp von Meta etwa ist auf jeder Website ein anderes. Android erlaubt jeder App mit Internetzugriff, auf „localhost“ zu lauschen, der internen Netzwerkadresse des Telefons, und Browser auf demselben Telefon können sie erreichen, ohne den Nutzer zu fragen.

## Was geschah

Am 3. Juni 2025 veröffentlichten Forscher von IMDEA Networks, der KU Leuven und der Radboud-Universität „Local Mess“. Sie stellten fest, dass die Apps Facebook und Instagram von Meta und mehrere Apps von Yandex, darunter Maps, Navigator, Browser und Search, still auf festen lokalen Ports lauschten. Besuchte der Nutzer dann in einem mobilen Browser eine Website mit Meta Pixel oder Yandex Metrica, übergab das Skript über diese Ports Kennungen an die App.

Im Fall von Meta schickte das Pixel das Cookie _fbp an die App Facebook oder Instagram, die es zusammen mit den dauerhaften Kennungen des Nutzers an Meta schickte und so den Webbesuch mit einem angemeldeten Konto verknüpfte. Im Fall von Yandex gab die App die Android-Werbe-ID des Telefons und andere Kennungen an das Skript zurück, das sie an die Server von Yandex schickte. Die Forscher datieren die Nutzung dieser Methode durch Yandex auf 2017 und durch Meta auf September 2024.

Ihr Crawl der 100.000 meistbesuchten Websites ergab, dass Meta Pixel auf etwa 15.700 Websites, die aus Europa aufgerufen wurden, und 17.200 aus den USA an localhost sendete, Yandex Metrica auf etwa 1.300. Auf den meisten dieser Websites geschah das sogar, ohne dass Cookies akzeptiert wurden. Die Forscher zeigten außerdem, dass wegen der einfachen Webanfragen der Methode von Yandex jede andere App, die auf denselben Ports lauschte, lesen konnte, welche Websites der Nutzer besuchte; sie fanden keine andere App, die das tat.

Am Tag der Veröffentlichung schrieben die Forscher, das Pixel-Skript von Meta sende nicht mehr an localhost und sein Code sei fast vollständig entfernt worden, und auch Yandex habe aufgehört. Ihr begutachtetes Paper wurde für das 35. USENIX Security Symposium im Jahr 2026 angenommen.

## Wer betroffen ist

Android-Nutzer, die die Apps Facebook, Instagram oder die genannten Yandex-Apps installiert hatten und Websites mit diesen Skripten besuchten. Laut den Forschern funktionierte die Methode selbst dann, wenn der Nutzer im Browser nicht angemeldet war, den Inkognito-Modus nutzte oder Cookies löschte. In ihren Tests waren Chrome und Edge von beiden Methoden betroffen, Firefox von der von Yandex, DuckDuckGo minimal und Brave von keiner. Unter iOS fanden sie keine Belege dafür, sagen aber, es sei dort technisch möglich.

## Was man tun kann

Laut den Forschern stoppen weder die Berechtigungskontrollen von Android noch der Inkognito-Modus, das Zurücksetzen der Werbe-ID oder das Löschen von Cookies diese Methode. Korrekturen kamen nach der Offenlegung durch die Forscher von den Browserherstellern: Chrome 137, veröffentlicht am 26. Mai 2025, blockiert die Ports und die von Meta genutzte Technik, zunächst für einen Teil der Nutzer; Firefox 139 blockiert die Ports; DuckDuckGo passte seine Sperrliste an; Brave fragte bereits vor einem Zugriff auf localhost um Zustimmung. Einen aktuellen Browser mit diesen Schutzmaßnahmen zu verwenden, ist der Schritt, den die Quellen beschreiben.

## Was umstritten oder unbekannt ist

Meta trat in Gespräche mit Google ein, „um ein mögliches Missverständnis bei der Anwendung ihrer Richtlinien auszuräumen“, berichtet Privacy International, und entfernte den Code am Tag der Veröffentlichung der Forschung, ohne eine Erklärung zu geben. In den gelesenen Quellen fand sich keine öffentliche Antwort von Yandex. Laut den Forschern veröffentlichten Meta und Yandex keine Dokumentation der Methode, und Meta gab Entwicklern, die 2024 in seinen Foren danach fragten, keine Erklärung. Warum Meta am Tag der Veröffentlichung aufhörte, ist nicht bekannt.

## Quellen

- Forscher von Local Mess (IMDEA Networks, KU Leuven, Radboud University), [Disclosure: Covert Web-to-App Tracking via Localhost on Android](https://localmess.github.io/), 3. Juni 2025, mit späteren Aktualisierungen.
- Privacy International, [Meta and Yandex break security to save their business model](https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model), 16. Juli 2025.
