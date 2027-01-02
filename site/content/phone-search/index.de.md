---
title: "Wenn jemand Ihr Telefon durchsehen könnte"
description: "Was die Einstellung „Nichts auf diesem Telefon behalten“ von Datapavan behält und was nicht, was sie nicht verbergen kann und was Sie tun können, bevor jemand Ihr Telefon durchsieht."
---

Jemand könnte Ihr Telefon durchsehen: an einer Grenze oder einer Kontrollstelle, oder jemand aus Ihrer Familie, Ihre
Partnerin oder Ihr Partner oder Ihr Arbeitgeber. Datapavan hat dafür eine Einstellung, **Nichts auf diesem Telefon
behalten**. Diese Seite erklärt, was sie behält und was nicht, was keine App verbergen kann und was Sie vor einer
Durchsuchung tun können.

Sie beschreibt Version 0.2.2 von Datapavan Basic und Datapavan Advanced. Wenn hier etwas falsch oder unklar ist,
[sagen Sie es uns](https://github.com/visadahyu/datapavan/issues).

## Die Frage

Wenn Sie eine der beiden Editionen zum ersten Mal öffnen, fragt sie:

> Könnte jemand anderes dieses Telefon durchsehen? Zum Beispiel an einer Grenze oder einer Kontrollstelle, oder jemand
> aus Ihrer Familie, Ihre Partnerin oder Ihr Partner oder Ihr Arbeitgeber.

„Ja“ und „Ich bin nicht sicher“ schalten „Nichts auf diesem Telefon behalten“ ein; „Nein“ lässt es aus. „Ich bin nicht
sicher“ schaltet es ein, weil das der sicherere Fehler ist: Bleibt es versehentlich aus, bleiben Dinge auf dem Telefon;
wird es versehentlich eingeschaltet, kostet das nur etwas Bequemlichkeit. Bevor Sie antworten, sagt der Bildschirm, was
die Einstellung ändert, was sie kostet und was sie nicht verbergen kann. Sie können sie jederzeit in den Einstellungen
ändern. Datapavan liest nie Ihren Standort, Ihre SIM-Karte oder Ihre Sprache, um die Antwort zu erraten, und nichts
daran nennt ein Land.

Datapavan Basic prüft nichts, bis Sie antworten, damit es nichts behält, bevor Sie gewählt haben. Datapavan Basic und
Datapavan Advanced haben jeweils einen eigenen Schalter: Wenn Sie beide haben, antworten Sie in beiden.

## Was sie behält und was nicht

Das Ziel ist, dass in Datapavan nichts Nützliches gefunden wird, nicht, dass nichts gefunden wird. Die Prüfungen von
Datapavan lassen sich jederzeit am Telefon wiederholen, daher behält es mit dieser Einstellung keinen Verlauf dessen,
was Sie oder andere Apps getan haben.

**In beiden Editionen**, wenn sie eingeschaltet ist:

- Der Verlauf des Plans, die Prüfung der Sensoren und die Ergebnisse der letzten Prüfung Ihrer Apps bleiben nur im
  Arbeitsspeicher. Sie verschwinden, wenn sich der Bildschirm ausschaltet oder die App beendet wird. Wenn Sie
  Datapavan verlassen, um etwas in den Einstellungen von Android zu ändern, bleiben sie erhalten, sodass Sie eine
  Änderung noch rückgängig machen können, bis sich der Bildschirm ausschaltet.
- Wenn sich der Bildschirm ausschaltet, schließen sich die Bildschirme von Datapavan, und nichts von einer App, die Sie
  angesehen haben, kehrt zurück.
- Ab Android 14 teilt Android einer App im Hintergrund möglicherweise erst später mit, dass sich der Bildschirm
  ausgeschaltet hat. Beides geschieht dann, wenn Sie Datapavan das nächste Mal öffnen oder wenn Android es beendet,
  was Stunden später sein kann.
- Datapavan verschwindet aus der Liste der zuletzt verwendeten Apps, sobald Sie es verlassen.
- In Datapavan Basic bleiben die Telefone, die es sich bei einer Prüfung mit einem zweiten Telefon mit Ihrer Erlaubnis
  merkt, nur im Arbeitsspeicher und verschwinden im selben Moment wie der Verlauf des Plans. Das Einschalten der
  Einstellung löscht die, die es sich vorher gemerkt hat.
- Tastaturen werden gebeten, nicht aus dem zu lernen, was Sie in Datapavan eingeben. Manche Tastaturen ignorieren das.
- Ein Wert, den Sie kopieren, etwa ein Fingerabdruck oder ein Passwort, wird als vertraulich markiert, damit die
  Vorschau der Zwischenablage ihn nicht zeigt (ab Android 13).
- Kein anderes Telefon kann dieses bei einer späteren Prüfung mit einem zweiten Telefon wiedererkennen. Wer dieses
  Telefon prüft, bekommt eine Antwort nur für dieses eine Mal. Wenn Sie vorher einem Telefon erlaubt haben, dieses
  wiederzuerkennen, endet das mit dem Einschalten dieser Einstellung, und bei seiner nächsten Prüfung sagt jenes
  Telefon, dass es dieses nicht wiedererkennt. Die Seite mit den Ziffern sieht gleich aus, ob diese Einstellung an
  oder aus ist. Aber wenn jemand will, dass Sie auf „Dieses Telefon vom anderen wiedererkennen lassen“ tippen, sagt
  die nächste Seite, dass dieses Telefon das nicht kann. Wer darauf besteht oder oft prüft, kann also erraten, dass
  die Einstellung an ist.

**In Datapavan Advanced** außerdem:

- Das Verbindungsprotokoll behält nichts, egal was Sie vorher gewählt haben, und „Protokollieren, wohin sich Apps über
  Ihr Tool, WireGuard oder einen Proxy verbinden“ ist aus.
- „Now“, der Bildschirm, der zeigt, was Apps tun, zeigt nur, was seit dem letzten Einschalten des Bildschirms geschehen
  ist, und erst nachdem Sie den eigenen Code von Datapavan Advanced eingegeben haben. Ein Telefon, das nach dem Sperren
  übergeben wird, zeigt nichts von davor.
- Wo Ihr Umgehungs-Tool zu finden ist, wird bei jedem Start neu gesucht, sodass ein Tool, das Sie deinstalliert haben,
  keine Spur hinterlässt.
- Wenn Sie wählen, in „Now“ mehr von einer App oder einem Tool zu sehen, gilt diese Wahl, bis sich der Bildschirm
  ausschaltet, und nichts davon wird aufgezeichnet.
- Die Benachrichtigung mit der Zusammenfassung ist aus. Datapavan Advanced zeigt dann Benachrichtigungen nur noch, um
  Ihnen etwas über sein VPN mitzuteilen, etwa dass Apps zurückgehalten werden, bis Sie das Telefon entsperren: Sie nennen
  keine App und kein Tool, und der Sperrbildschirm zeigt nur ihren Titel. Die Kachel in den Schnelleinstellungen zeigt
  nur, ob es an oder aus ist.
- Die Seite „Die letzten sieben Tage“ und der Brief an den Entwickler einer App fehlen, weil beide aus dem entstehen,
  was aufgezeichnet wurde.
- Wenn Sie gewählt haben, was neu installierte Apps dürfen, bleibt die Liste, an der Datapavan eine neue App erkennt,
  nur im Arbeitsspeicher. Eine App, die Sie installieren, während das VPN von Datapavan Advanced aus ist, zählt dann
  als eine, die schon vorher da war, und Ihre Auswahl für neue Apps gilt für sie nicht.

**Was sie behält**, weil sie ohne das nicht funktionieren kann:

- den Schalter selbst, Ihre Einstellungen für Darstellung und Sprache sowie die Datenpakete, die öffentliche Listen
  sind;
- in Datapavan Advanced: die Apps, die Sie über Ihr Umgehungs-Tool leiten, und das Passwort, das Datapavan dafür
  erstellt hat, die Apps, die Sie vom VPN von Datapavan ausschließen, die Einstellungen der Tracker-Blockierung und
  die Tracker, die Sie erlaubt haben, die Apps, denen Sie weniger Internet gegeben haben, und was Sie für neue gewählt
  haben, Ihre DNS-Einstellungen sowie die Wahl, Apps über den eigenen Proxy eines Netzwerks zu leiten. Sie sehen sie
  erst, nachdem Sie den Code von Datapavan Advanced eingegeben haben, und „Jetzt alles löschen“ löscht sie. Sie liegen
  in einer Datei, verschlüsselt mit einem Schlüssel, den der Schlüsselspeicher von Android verwahrt, sodass eine Kopie
  der Dateien des Telefons nichts davon zeigt, es sei denn, wer sie angefertigt hat, kann auf diesem Telefon Code als
  Datapavan Advanced ausführen;
- in Datapavan Advanced Ihre WireGuard-Konfigurationen, verschlüsselt mit einem Schlüssel in der sicheren Hardware des
  Telefons, der sich nur öffnen lässt, solange das Telefon entsperrt ist. Startet Datapavan neu, während das Telefon
  gesperrt ist, warten die Apps, die über sie gehen, bis Sie es entsperren.
- in Datapavan Advanced einige Angaben zu seinem VPN selbst, etwa wie viele Male hintereinander es von selbst zurückkam
  und, unter Android 10, wie oft Android gefragt wurde, zu welcher App eine Verbindung gehört. Sie nennen keine App,
  zeigen aber, wann das VPN zuletzt lief.

## Was sie nicht verbergen kann

- **Dass Datapavan installiert ist.** Ohne Root kann sich keine App verstecken. Die App-Liste von Android zeigt
  Datapavan. Die eigenen Aufzeichnungen von Android können zeigen, dass Sie es benutzt haben: Bildschirmzeit, Akku- und
  Datennutzung sowie die zuletzt geöffneten Apps.
- **Dass Datapavan Advanced ein VPN ist.** Solange es läuft, zeigt Android das Schlüsselsymbol. Sobald Sie ihm erlaubt
  haben, sein VPN einzurichten, nennen die VPN-Einstellungen von Android es, auch wenn es aus ist.
- **Dass diese Einstellung an ist.** Wer Ihr entsperrtes Telefon hat, kann die Einstellungen von Datapavan öffnen und
  sie sehen.
- **Wohin sich Ihr Umgehungs-Tool verbindet.** Solange es läuft, zeigt „Now“, wohin es sich verbindet, bis sich der
  Bildschirm ausschaltet, und zwar jeweils zehn Minuten lang nach dem Ende einer Verbindung: seine Server, Brücken und
  Relays sowie die Websites, die es für die Apps, die Sie darüber leiten, direkt erreicht. Das liegt hinter dem eigenen
  Code von Datapavan Advanced. Wer den Code bekommt, sieht sie und könnte eine Brücke oder einen Server für alle sperren
  lassen, die sich darüber verbinden.
- **Dass Datapavan Basic die Kamera benutzt hat.** Wenn Sie ein anderes Telefon prüfen und Datapavan Basic dessen
  Codes mit der Kamera lesen lassen, vermerkt Android das und zeigt es ab Android 12 eine Zeit lang in seinen
  Einstellungen.

Es kostet auch etwas: Sie können eine Änderung nur rückgängig machen, bis sich der Bildschirm ausschaltet, jede Prüfung
Ihrer Apps liest jede App erneut, und Datapavan Advanced fragt jedes Mal nach seinem Code, wenn Sie zu ihm zurückkehren.
Auf einem Mittelklasse-Telefon von 2019 mit etwa 400 Apps, die eigenen Apps von Android mitgezählt, dauerte jede Prüfung etwa
15 Sekunden, bei den ersten Starts nach einer Installation oder einem Update bis zu etwa 20 Sekunden. Bei mehr Apps
dauert es länger.

Datapavan bietet kein getarntes Symbol und keinen getarnten Namen. Das würde nur den Launcher ändern: Die Einstellungen
von Android, die Bildschirme für Akku- und Datennutzung, Benachrichtigungen und bei Datapavan Advanced das VPN würden
weiterhin den echten Namen zeigen, und eine Tarnung, die entdeckt wird, kann schlimmer aussehen als eine gewöhnliche
Sicherheits-App, die offen zu sehen ist.

## Der eigene Code von Datapavan Advanced

Mit „Nichts auf diesem Telefon behalten“ hat Datapavan Advanced einen eigenen Code, der sich mit dem Entsperrcode Ihres
Telefons nicht öffnen lässt, damit ein unter Druck entsperrtes Telefon nicht auch ihn öffnet. Er besteht aus mindestens
6 Ziffern oder Buchstaben und wird nie gespeichert. Datapavan Advanced sperrt sich, wenn sich der Bildschirm ausschaltet
und sobald Sie seine Bildschirme verlassen. Nach fünf falschen Codes wartet jeder Versuch länger; nach falschen Codes
wird nichts gelöscht. Er ist absichtlich kein Fingerabdruck und keine Gesichtserkennung: Beides lässt sich leichter
erzwingen als ein Code. Wenn Sie ihn vergessen, bietet „Code vergessen“ nur an, das zu löschen, was er schützt.

### Eine WireGuard-Konfiguration aus einer Datei hinzufügen

Um eine Datei, ein Bild oder ein Foto auszuwählen, verlassen Sie Datapavan und wechseln zu einem Bildschirm von
Android. Datapavan Advanced sperrt sich, wenn Sie es verlassen, und fragt nach seinem Code, bevor es zeigt, was Sie
ausgewählt haben.

- **Während Sie auswählen, kann die Liste der zuletzt verwendeten Apps Datapavan zeigen,** mit den Namen Ihrer Dateien
  oder dem Kamerabild des Codes. Wenn Sie den Bildschirm von Android mit der Startbildschirmtaste verlassen, bleibt er
  dahinter geöffnet, bis sich der Bildschirm des Telefons ausschaltet.
- **Die Bildauswahl von Android verdeckt möglicherweise nur einen Teil der Seite von Datapavan.** Dann sperrt sich
  Datapavan nicht: Es ist unter der Bildauswahl noch offen und fragt nach keinem Code. Geben Sie das Telefon dort
  nicht aus der Hand.
- **In zwei Fällen kann der Bildschirm von Android noch offen sein, nachdem das Telefon gesperrt und wieder entsperrt
  wurde:** ab Android 14, wenn das VPN von Datapavan aus ist, vor allem wenn Sie zwischendurch zu einer anderen App
  gewechselt sind; und wenn Android Datapavan geschlossen hat, um Arbeitsspeicher freizugeben. Wer das entsperrte
  Telefon in der Hand hält, kann dann sehen, dass Sie dabei waren, eine Datei auszuwählen, und die Namen Ihrer
  Dateien. Datapavan selbst bleibt gesperrt. Gehen Sie vom Bildschirm von Android zurück, bevor Sie das Telefon
  weglegen.
- **Die Datei selbst bleibt dort, wo Ihr Browser sie gespeichert hat, und sie enthält den privaten Schlüssel.** Ein
  Bild des Codes ebenso. Sobald der Server der Konfiguration zum ersten Mal geantwortet hat und solange Sie noch auf
  der Seite sind, kann Datapavan anbieten, die Datei zu löschen, wenn sie im eigenen Speicher des Telefons liegt. Mit
  dieser Einstellung kommt dieses Angebot selten, denn das Verlassen der Seite beendet es. Löschen Sie die Datei oder
  das Bild dann selbst. Ein zweiter Download, eine Sicherung oder eine Kopie in einer Cloud bleibt.

## Vor einer Durchsuchung deinstallieren

Um gar keine Spur von Datapavan zu hinterlassen, deinstallieren Sie es, bevor das Telefon durchgesehen wird, und
installieren Sie es danach erneut aus einer Quelle, der Sie vertrauen. Eine APK-Datei, die in Ihren Downloads liegt,
würde ebenfalls gefunden.

- Das Deinstallieren von Datapavan Basic löscht auch seine Einstellungen. Ist „Nichts auf diesem Telefon behalten“ aus,
  löscht es außerdem den Verlauf des Plans und die Prüfung der Sensoren.
- Das Deinstallieren von Datapavan Advanced löscht auch seinen eigenen Code und Ihre WireGuard-Konfigurationen. Es vergisst,
  welche Apps über Ihr Tool gehen und welche Tracker Sie erlaubt haben. Sie müssten alles neu einrichten.
- Google Play behält Datapavan Basic in der App-Liste Ihres Google-Kontos, auch nachdem Sie es deinstalliert haben.

## Das vertrauliche Profil von Android

Ab Android 15 verbirgt das vertrauliche Profil von Android, wo der Hersteller Ihres Telefons es anbietet, die darin
installierten Apps im Launcher, in den zuletzt verwendeten Apps, in Benachrichtigungen und in den Einstellungen, solange
es gesperrt ist
([Dokumentation von Android](https://source.android.com/docs/security/features/private-space)). Jemand kann Sie
trotzdem auffordern, es zu öffnen.

- Datapavan Basic kann dort installiert werden, prüft dann aber nur die Apps im Profil, nicht die übrigen auf Ihrem Telefon.
- Datapavan Advanced eignet sich nicht dafür: Die Apps des Profils halten an, solange es gesperrt ist, und ein VPN deckt
  nur die Apps seines eigenen Profils ab.

## Eine Panik-App und „Jetzt alles löschen“

Wenn „Nichts auf diesem Telefon behalten“ an ist, steht **„Jetzt alles löschen“** im Hauptmenü jeder Edition und auf
dem Sperrbildschirm von Datapavan Advanced: ein Tippen und eine Bestätigung. Es löscht alles, was Datapavan behält,
außer dem Schalter, Ihren Einstellungen für Darstellung und Sprache, den Datenpaketen, dem eigenen Code von Datapavan
Advanced und der Panik-App, die Sie verbunden haben, damit niemand, der das Telefon danach in der Hand hat, einen neuen
Code festlegen und „Now“ ansehen kann. Es löscht auch Ihre WireGuard-Konfigurationen und die Schlüssel, die sie
geöffnet haben. Apps, die Sie über Ihr Tool oder eine WireGuard-Konfiguration leiten, gehen weiter diesen Weg, bis das
VPN von Datapavan Advanced stoppt, damit in der Zwischenzeit keine von ihnen direkt ins Internet geht.
Was dafür nötig ist, etwa das Passwort Ihres Tools, bleibt im Arbeitsspeicher, bis das VPN stoppt: Schalten Sie das
VPN aus, um auch das zu löschen. Danach wählen Sie die Apps erneut aus.
Startet Android das VPN von selbst neu, bevor Sie es tun, wie es ein durchgehend aktives VPN nach einem
Neustart des Telefons tut, hält es jede App zurück, damit keine direkt ins Internet geht, bis Sie die Einrichtung von
Datapavan Advanced erneut abgeschlossen haben: Deren erste Zeile sagt das, sobald Sie seinen Code eingeben.

Beide Editionen reagieren auch auf eine **Panik-App** wie [Ripple](https://guardianproject.info/code/panickit/), die
über eine Schaltfläche oder eine Verknüpfung ein Signal senden kann. Sie verbinden sie selbst, von der Panik-App aus,
und bestätigen das in Datapavan; nichts verbindet sie für Sie. Nur die App, die Sie verbunden haben, geprüft anhand
ihres Paketnamens und ihres Signaturzertifikats, kann Datapavan dazu bringen, alles zu löschen. Wenn „Nichts auf
diesem Telefon behalten“ aus ist und Sie gewählt haben, dass das Signal alles löscht, löscht es auch die Schlüssel, an
denen andere Telefone dieses wiedererkennen, und in Datapavan Basic die Telefone, die es sich gemerkt hat. Ein
Telefon, das dieses wiedererkennen konnte, sagt dann bei seiner nächsten Prüfung, dass es dieses nicht wiedererkennt.
Datapavan Basic und Datapavan Advanced löschen jeweils nur das Eigene. Ein Signal von jeder anderen App sperrt nur
Datapavan Advanced und bewirkt in Basic nichts. Das Verbinden einer Panik-App verlangt immer zuerst den Code von
Datapavan Advanced, wenn einer festgelegt ist.

## Löschen, während jemand zusieht

Datapavan hat keinen zweiten Code, der alles löscht, keinen Täuschungscode, der eine leere App öffnet, und kein Löschen
nach falschen Codes. Mit dieser Einstellung bleibt im Moment einer Durchsuchung wenig zu löschen, und ein Löschen, wenn
Sie eines wollen, kann vorher geschehen.

Manche Systeme bieten einen solchen Code für das ganze Telefon: GrapheneOS hat eine sogenannte Duress-PIN, die das
Telefon löscht, wenn sie eingegeben wird ([GrapheneOS](https://grapheneos.org/features)). Wer ein Telefon vor den Augen einer durchsuchenden
Person löscht, kann dafür selbst angeklagt werden: 2025 wurde ein Reisender, dessen Telefon bei einer Durchsuchung an
der Grenze auf diese Weise gelöscht worden sein soll, nach einem Gesetz gegen die Zerstörung von Gegenständen zur
Verhinderung ihrer Beschlagnahme angeklagt und plädierte auf nicht schuldig
([Freedom of the Press Foundation](https://freedom.press/digisec/blog/protester-targeted-by-doj-over-phone-wiping-duress-passcode/)).
Datapavan empfiehlt weder das eine noch das andere; die Wahl liegt bei Ihnen.
