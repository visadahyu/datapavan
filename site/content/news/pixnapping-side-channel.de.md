---
title: "Pixnapping: Eine Android-App ohne Berechtigungen konnte die Bildschirme anderer Apps lesen"
date: 2025-10-13
categories: ["flaws"]
params:
  source: "Pixnapping researchers"
  link: "https://www.pixnapping.com/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/"
  what: "Universitätsforscher zeigten, dass eine bösartige App ohne Berechtigungen auf Telefonen vom Typ Pixel 6 bis 9 und Galaxy S25 Pixel für Pixel nachbilden kann, was andere Apps anzeigen, einschließlich Zwei-Faktor-Codes. Googles Patch vom September 2025 wurde umgangen, und eine weitere Behebung war geplant."
  why: "Es ist keine Berechtigung nötig, daher würde eine Berechtigungsliste es nicht verraten. Die Forscher sagen, sie wüssten nicht, ob echte Angriffe es nutzen."
  disputed: "Google sagte The Register, wie die Forscher berichten, es werde im Android-Sicherheitsbulletin vom Dezember 2025 einen zusätzlichen Patch herausgeben. Ob echte Angriffe die Technik nutzen, ist nicht bekannt."
---

## Hintergrund

Unter Android soll eine App nicht sehen, was andere Apps auf dem Bildschirm zeigen, außer der Nutzer erlaubt es, etwa durch die Erlaubnis zur Bildschirmaufnahme. Ein Seitenkanal ist ein indirekter Weg, Geheimnisse zu erfahren, etwa indem man misst, wie lange ein Vorgang dauert. Die Forscher hinter Pixnapping hatten zuvor GPU.zip gefunden, einen Seitenkanal in Grafikhardware, der Informationen darüber preisgibt, was gezeichnet wird.

## Was geschah

Forscher der University of California, Berkeley, der University of Washington, der University of California, San Diego und der Carnegie Mellon University veröffentlichten Pixnapping am 13. Oktober 2025, mit einem Paper für die ACM Conference on Computer and Communications Security im selben Monat. Es ist eine Klasse von Angriffen, mit der eine bösartige Android-App heimlich lesen kann, was andere Apps oder Websites anzeigen.

Die bösartige App öffnet die Ziel-App, etwa Google Authenticator, damit deren Inhalt gezeichnet wird; legt halbtransparente Fenster über ausgewählte Pixel und wendet die Fensterunschärfe-Funktion von Android darauf an; und misst über den Seitenkanal GPU.zip die Zeit des Zeichnens, um die Farbe jedes Pixels zu ermitteln, eines nach dem anderen. Texterkennung auf den gewonnenen Pixeln setzt dann den Inhalt zusammen, als hätte die App einen Screenshot gemacht, den sie nicht hätte machen dürfen. Das Paper der Forscher gibt die Leckrate mit 0,6 bis 2,1 Pixeln pro Sekunde an, genug, um die Zwei-Faktor-Codes von Google Authenticator in unter 30 Sekunden zu stehlen und den Angriff dabei vor dem Nutzer zu verbergen. Die Forscher gewannen Daten aus Gmail und Google-Konten im Browser sowie aus Signal, Google Authenticator, Venmo und Google Maps.

Die Forscher informierten Google am 24. Februar 2025. Google stufte den Schweregrad der Lücke als „High“ ein und vergab CVE-2025-48561. Sein Patch im Android-Sicherheitsbulletin vom September 2025 begrenzte, wie viele Activities eine App unscharf machen kann, doch die Forscher fanden einen Weg darum herum, den Google ebenfalls als „High“ einstufte. Ein Sprecher von Google sagte The Register, der September-Patch „entschärft teilweise“ das Problem, und ein zusätzlicher Patch werde im Bulletin vom Dezember 2025 kommen. Davon getrennt fanden die Forscher einen Weg, mit dem eine App erkennen kann, welche anderen Apps installiert sind, den Google als „Low“ einstufte und mit „Won't fix (Infeasible)“ schloss.

## Wer betroffen ist

Die Forscher führten den Angriff auf Google Pixel 6, 7, 8 und 9 und dem Samsung Galaxy S25 mit Android 13 bis 16 vor. Sie haben nicht bestätigt, ob Geräte anderer Hersteller betroffen sind, sagen aber, die Mechanismen, auf denen er beruht, seien typischerweise auf allen Android-Geräten verfügbar. Jede App kann ihn ausführen, selbst eine ganz ohne Berechtigungen. Alles, was auf dem Bildschirm der Ziel-App sichtbar ist, kann gestohlen werden; Geheimnisse, die gespeichert, aber nie angezeigt werden, nicht.

## Was man tun kann

Der Rat der Forscher an Nutzer lautet, Android-Sicherheitspatches zu installieren, sobald sie verfügbar sind. Sie kennen keinen Weg, wie App-Entwickler ihre Nutzer schützen könnten.

## Was umstritten oder unbekannt ist

Ob Pixnapping bei echten Angriffen genutzt wird, ist nicht bekannt; Google sagte The Register, es habe keine Belege für eine Ausnutzung in freier Wildbahn gesehen. Stand Oktober 2025 hatte sich kein Hersteller von Grafikchips verpflichtet, den Seitenkanal GPU.zip zu beheben. Einer der Forscher sagte The Register, Google arbeite noch an vollständigen Korrekturen, und die Forscher kennten deren Stand nicht. Das Android-Sicherheitsbulletin von Google vom Dezember 2025, das für diese Meldung gelesen wurde, nennt CVE-2025-48561 nicht, daher zeigen die gelesenen Quellen nicht, unter welcher Kennung die weitere Korrektur ausgeliefert wurde oder ob sie den Angriff verhindert.

## Quellen

- Forscher von Pixnapping, [Pixnapping Attack](https://www.pixnapping.com/), zuletzt aktualisiert am 13. Oktober 2025.
- Alan Wang und andere, [Pixnapping: Bringing Pixel Stealing out of the Stone Age](https://www.pixnapping.com/pixnapping.pdf), das Paper der Forscher für die ACM CCS 2025.
- BleepingComputer, [Bericht über den Pixnapping-Angriff](https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/), Oktober 2025.
- The Register, [Android Pixnapping attack can capture app data like 2FA info](https://www.theregister.com/2025/10/13/android_pixnapping_attack_captures_2fa_codes/), 13. Oktober 2025.
- Android, [Android Security Bulletin, December 2025](https://source.android.com/docs/security/bulletin/2025-12-01), veröffentlicht am 1. Dezember 2025.
