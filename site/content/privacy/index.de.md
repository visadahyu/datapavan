---
title: "Hinweise zum Datenschutz"
---

Dies ist eine Übersetzung. Maßgeblich ist der [englische Text](https://datapavan.org/privacy/).

- **Gültig ab:** 2026-11-07
- **Aktualisiert:** 2026-12-09, mit den Zeilen zu Datapavan Advanced für Version 0.2.0, mit dem, was die Prüfung über die Identität des Telefons liest (ADR 0056), der Frage, die beide Editionen
  zuerst stellen (ADR 0047), den Anzeichen zur eigenen Kopie von Datapavan, mit den Screenshots und Aufzeichnungen,
  die Android ihr meldet (ADR 0040), und den Benachrichtigungen und Netzwerkberechtigungen von Advanced; und
  2026-12-15, mit dem, was 0.3.0 beiden Editionen bringt (ADRs 0060, 0061 und 0062): dem Sensorprotokoll, der
  Berechtigung per USB, den Zählungen nach Art des Ziels, dem Basiswert und seinen Markierungen und den Nachweisen des
  Transparenzprotokolls; und 2026-12-19, mit der letzten Nutzung der Zwischenablage durch jede App, wie Android sie
  aufzeichnet, über dieselbe Berechtigung (ADR 0060); und 2026-12-21, mit dem, was das Sensorprotokoll als Anruf
  zählt: nur die eigenen Anrufe Ihres Telefons (ADR 0060); und 2026-12-22, mit dem, was der Zeitpunkt einer letzten
  Nutzung bedeutet, wann Datapavan Advanced die App nennt, die das Mikrofon oder eine Kamera genutzt hat, und was die
  per USB erteilte Berechtigung einer dafür gebauten App öffnen kann; Datapavan ist keine solche App (ADR 0060); und
  2026-12-23, mit der Nummer der Version, die bringt, was unten mit „ab 0.3.0“ gekennzeichnet ist und hier bis zu
  diesem Tag 0.2.2 hieß: 0.2.2 ist jetzt eine kleinere Aktualisierung, die zuerst kommt und nichts davon enthält; und
  am selben Tag, mit den Zahlen, die der Basiswert für jede App enthält (ADR 0061), mit dem, was das Sensorprotokoll
  von einem Tag mit Anrufen behält, und damit, dass das
  Verbindungsprotokoll zeigen kann, was Ihre Telefon-App und die Google Play-Dienste rund um einen Anruf senden (ADR
  0060); und 2026-12-24, mit dem, was 0.2.2 in Datapavan Advanced ändert: wann der Schlüssel eines Resolvers geholt
  wird, welche Namen an den verschlüsselten Wegen vorbeigehen können, was die Zusammenfassung über Daten sagt, die
  ohne App-Namen gesendet wurden, was davon durch Ihre WireGuard-Standardkonfiguration geht, was sich unter Android 10
  ändert, was nach „Jetzt alles löschen“ im Arbeitsspeicher bleibt, und seine neuen Hinweise; und in beiden Editionen,
  was über die SIM des Telefons gefragt wird; und 2026-12-25, mit dem, was der Eintrag eines Tages im Sensorprotokoll
  über die Apps darin sagt und was Benachrichtigungen über die Nutzung des Mikrofons und der Kameras sagen können,
  jede nur, wenn Sie sie einschalten (ADR 0060), mit der Anfrage, die Datapavan Advanced selbst an einen Resolver
  stellt, wenn er spät antwortet, und mit dem, was es von Verbindungen, die Apps offen halten, im Arbeitsspeicher
  behält; und 2026-12-26, mit dem Schalter „Only Oblivious DoH“, den 0.3.0 in Datapavan Advanced bringt, mit dem, was
  diese Version aus Androids eigener Zählung des Datenverkehrs außerhalb des VPN von Datapavan liest, und damit, wie
  lange „Now“ das Sensorprotokoll behält (ADR 0060); und am selben Tag, mit dem, was Datapavan Advanced von Androids
  Aufzeichnung der letzten Nutzung behält, wie genau die Zeitangabe auf der Seite einer App ist, und dem Ja, um das
  Datapavan bittet, bevor es irgendetwas davon liest (ADR 0060); und 2026-12-27, mit dem, was 0.3.0 davon zählt, wie
  eine App sendet, und dem, was das Verbindungsprotokoll enthält, damit sich die Tage einer App vergleichen lassen (ADR
  0037 und 0061); und 2026-12-28, mit dem, was mit E-Mails geschieht, die Sie an das Projekt schreiben
- **Verantwortlich:** der Maintainer von Datapavan (mehdashti), bis die Visadahyu-Stiftung gegründet ist

**Datapavan sammelt keine Daten über Sie.**

## Was das in der Praxis bedeutet

- **Keine Nutzungsanalyse, keine Absturzberichte, keine Telemetrie.** Die App enthält keine SDKs von Dritten, die Daten senden könnten.
- **Keine Konten.** Sie registrieren sich nie und geben uns nie etwas, es sei denn, Sie entscheiden sich, uns zu schreiben ([Kontakt](#kontakt)).
- **Keine Server, die Nutzerdaten empfangen.** Die App kontaktiert keine. Wenn Sie uns schreiben, liegt Ihre E-Mail auf unserem Mailserver ([Kontakt](#kontakt)). Die Website des Projekts, datapavan.org, ist statisch und führt kein Zugriffsprotokoll. Auch über die Downloads, die sie anbietet, führt sie keine Aufzeichnungen. Downloads von GitHub und aus App-Stores unterliegen deren eigenen Richtlinien.
- **Alles bleibt auf Ihrem Telefon.** Die gesamte Analyse findet auf dem Gerät statt. Die eigenen Daten von Datapavan liegen im privaten Speicher der App.
- **Keine Sicherungen verlassen das Telefon.** Die Cloud-Sicherung von Android und die Übertragung von Gerät zu Gerät sind für die Daten von Datapavan deaktiviert.
- **Die Deinstallation löscht die Daten von Datapavan.**

## Was Datapavan auf Ihrem Telefon behält

- **Das Protokoll des Plans.** Für jede Änderung, die Sie über den Plan vornehmen: der Paketname der App,
  der Zeitpunkt, der geöffnete Bildschirm und was die App vorher und nachher hatte (ihre sensiblen
  Berechtigungen, ihre speziellen Zugriffe und die VPN-Berechtigung sowie ob sie aktiviert und installiert war).
  So können Sie eine Änderung rückgängig machen und sehen, ob eine zurückgekehrt ist. Auf dem Bildschirm des
  Protokolls lässt es sich mit einem Tippen löschen.
- **Die strenge Prüfung der Sensoren:** welchen Zugriff jede App hatte, als Sie sie geprüft haben.
- **Ihre Einstellungen:** die Darstellung und vor Android 13 die von Ihnen gewählte Sprache.
- **Die Ergebnisse der Tracker-Suche,** damit unveränderte Apps nicht erneut durchsucht werden, und von Ihnen
  importierte **Datenpakete**.
- **Anzeichen zur eigenen Kopie von Datapavan, nur im Arbeitsspeicher** (ab 0.2.0): was jeder ihrer Prozesse über sich
  selbst liest, um zu erkennen, ob ein Debugger, eine andere App, die Datapavan in sich ausführt, oder ein Werkzeug, das
  verändert, wie Apps laufen, vorhanden ist, und wie viele Screenshots ihrer Bildschirme laut Android seit ihrem Start
  aufgenommen wurden. Sie werden auf der Seite „Ist diese Kopie echt?“ angezeigt, nie auf den Speicher geschrieben und
  nie gesendet.

- **Nachweise des Transparenzprotokolls, die Sie importiert haben** (ab 0.3.0): Jeder besagt, dass eine von Datapavan
  veröffentlichte Datei, etwa eine seiner Apps oder ein Datenpaket, in einem öffentlichen Protokoll seiner
  Veröffentlichungen steht. Datapavan liest die eigene installierte App und die der anderen Edition, wo sie installiert
  ist, um sie mit den Nachweisen zu vergleichen, und behält kein Ergebnis; ein Nachweis selbst besagt nur, welche
  Version installiert ist, was das Telefon ohnehin zeigt, und wird daher auch mit „Nichts auf diesem Telefon behalten“
  behalten, wie die Datenpakete.

All das bleibt im privaten Speicher der App und wird nie gesichert oder gesendet. Wer Datapavan auf Ihrem
entsperrten Telefon öffnen kann, kann es sehen, genau wie den Rest der App.

**„Nichts auf diesem Telefon behalten“** (in den Einstellungen jeder Edition). Jede Edition fragt zuerst, ob jemand
anderes dieses Telefon durchsehen könnte, und zwar nach Ihrer Lage, nie danach, wo Sie sind: „Ja“ und „Ich bin nicht
sicher“ schalten es ein, „Nein“ lässt es aus. Nichts auf dem Telefon, etwa sein Standort, seine SIM oder seine
Sprache, wird gelesen, um die Antwort zu erraten. Datapavan Basic prüft nichts, bevor Sie antworten, damit es nichts
behält, bevor Sie gewählt haben; bis Sie antworten, verhält sich Datapavan Advanced so, als wäre es eingeschaltet. Ist
es eingeschaltet, werden das Protokoll des Plans, die Prüfung der Sensoren und die Ergebnisse der Suche nur im
Arbeitsspeicher behalten und verschwinden, wenn sich der Bildschirm ausschaltet oder die App beendet wird (ab Android
14, wenn Datapavan im Hintergrund ist, möglicherweise erst, wenn Sie es das nächste Mal öffnen oder Android es
beendet, was Stunden später sein kann); in Advanced behält das Verbindungsprotokoll nichts, wo Ihr Tool gefunden
wurde, wird bei jedem Start neu ermittelt, und die Apps und Tools, die Sie einzeln sehen wollten, werden nur im
Arbeitsspeicher behalten, bis sich der Bildschirm ausschaltet. Das Einschalten löscht, was es nicht behalten hätte. Es
behält eine kleine eigene Datei, die angibt, ob es eingeschaltet ist, und die auch jeder sehen kann, der die
Einstellungen öffnet. Ist es eingeschaltet, löscht „Jetzt alles löschen“ alles, was Datapavan behält, außer diesem
Schalter, Ihren Einstellungen für Darstellung und Sprache, den Datenpaketen, den importierten Nachweisen und der
verbundenen Panik-App, in beiden Editionen; in Advanced behält es auch den eigenen Code von Advanced. Solange das VPN
von Advanced läuft, bleibt im Arbeitsspeicher, was es braucht, um wie zuvor weiterzulaufen, damit in der Zwischenzeit
keine App direkt hinausgeht: Schalten Sie das VPN aus, um auch das zu löschen. Dazu gehören die Apps, die durch Ihr Tool
oder eine WireGuard-Konfiguration gehen, und die, die Sie ausgeschlossen haben, Ihr Tool mit seinem Passwort, der
Resolver und die Proxys, die Sie gewählt haben, und die Einstellungen der Tracker-Blockierung mit den Ergebnissen der
Suche. Android behält eine Kopie davon in seinem eigenen Arbeitsspeicher, falls der Prozess von Datapavan endet; eine
WireGuard-Konfiguration ist nicht in der Kopie. In den dauerhaften Speicher wird nichts davon geschrieben.

**Eine Panik-App, die Sie verbinden,** etwa Ripple: Datapavan behält ihren Paketnamen, den Fingerabdruck ihres
Signaturzertifikats und was ihr Signal bewirken soll, um sie von jeder anderen App zu unterscheiden. Der Teil von
Datapavan, der Paniksignale empfängt, ist, abgesehen vom Symbol der App, einer der Teile, die von anderen Apps gestartet werden
können; er liest nichts von dem, was sie senden, außer dem Signal selbst. Ein anderer, nur in Datapavan Advanced, ist
das, was ein langes Drücken auf seine Kacheln in den Schnelleinstellungen öffnet: Er liest nichts, was ihm gesendet
wird, und öffnet „Now“ erst, nachdem das Telefon entsperrt ist, hinter dem eigenen Code von Advanced, wo einer
festgelegt ist. Die Kacheln selbst können nur von den Schnelleinstellungen von Android gestartet werden. Ab 0.3.0 können
andere Apps, sobald Sie die Frage oben mit „Nein“ beantwortet haben, auch den Teil von Datapavan Advanced starten, der
sein Widget auf dem Startbildschirm zeichnet: Was auch immer ihm gesendet wird, er zeichnet nur das Widget neu.

**Was die Prüfung über das Telefon liest und nirgends behält.** Jede Prüfung bittet die sichere Hardware des Telefons
um eine signierte Angabe zum Zustand des Bootloaders und zum Sicherheitspatch und, ab Android 12 auf Telefonen, die
das anbieten, zu Hersteller und Modell, mit denen das Telefon im Werk eingerichtet wurde. Sie vergleicht diese mit den
Angaben des Systems und, wo die Hardware meldet, dass der Bootloader entsperrt oder das System nicht verifiziert ist,
den Build des Systemteils mit dem des Vendor-Teils, und liest, ob die Entwickleroptionen und das Debugging
eingeschaltet sind. Wenn Sie die Liste der Apps öffnen, die die Software des Telefons installiert hat, fragt Datapavan
Android, ohne eine Berechtigung, ob die Standard-SIM des Telefons gelesen werden kann, nach Namen, Codes und Land
ihres Mobilfunkanbieters, ob sie Datapavan besondere Rechte gibt (carrier privileges) und ob der Flugmodus an ist. Es
fragt nie nach Ihrer Telefonnummer oder den eigenen Nummern der SIM. Datapavan fragt Android nie nach der IMEI oder
der Seriennummer des Telefons, die Android ihm vorenthält. Die Angabe der Hardware kann eine Nummer der sicheren
Hardware selbst enthalten; Datapavan prüft sie und behält nichts davon. Ab 0.3.0 sagt Android Datapavan Basic, solange
es geöffnet ist, auch, ob das Mikrofon oder eine Kamera in Gebrauch ist, aber nicht, durch welche App; die Übersicht
zeigt das, solange es so ist. Nichts davon wird behalten oder gesendet: Jede Prüfung liest es neu, und die SIM wird
jedes Mal neu gelesen, wenn diese Liste sie zeigt.

**Androids Aufzeichnung der letzten Nutzung von Mikrofon und Kameras durch jede App, und der Zwischenablage** (ab 0.3.0,
nur wenn Sie es erlauben): Wenn Sie Datapavan die Berechtigung `GET_APP_OPS_STATS` einmal per USB von einem Computer aus
erteilen, mit seiner Anleitung, und danach in der App zustimmen, zeigt die Seite jeder App, wann diese App zuletzt das
Mikrofon oder eine Kamera genutzt hat, so wie Android es aufgezeichnet hat (ab Android 11 den Beginn dieser Nutzung,
unter Android 10 ihr Ende): 24 Stunden lang die Uhrzeit, danach nur den Tag (in Datapavan Advanced unter Android 10 und
11 beim Mikrofon und bei den Kameras von Anfang an nur den Tag). Für die eigenen Anruf-Apps des Telefons
zeigt sie nichts an, da deren letzte Nutzung Ihr letzter Anruf ist. Die Seite einer anderen App, die Telefonanrufe aufnimmt, kann aber zeigen, wann Ihr letzter Anruf war. Die Seite zeigt auch, wann Android zuletzt
aufgezeichnet hat, dass diese App die Zwischenablage gelesen hat (unter Android 10: danach gefragt hat, auch wenn es
abgelehnt wurde) oder benachrichtigt wurde, dass sich die Zwischenablage geändert hat: nur den Zeitpunkt, nie, was in
der Zwischenablage stand, denn das liest Datapavan nie. Von dem, was die Seite einer App zeigt, behält Datapavan
nichts: Android führt diese Aufzeichnung, und Datapavan liest sie, wenn es sie anzeigt, jeweils eine Art der Nutzung,
nur die des Mikrofons, der Kameras und der Zwischenablage. Datapavan Advanced liest die Aufzeichnung auch dann, wenn
sein Sensorprotokoll sieht, dass das Mikrofon oder eine Kamera genutzt wird, und behält bei dieser Nutzung die App
oder die Apps, die sie als möglich übrig lässt, 24 Stunden lang im Arbeitsspeicher; und in Ihrem Verbindungsprotokoll,
wenn Sie eines führen, nur die eine App, wo sie jede andere ausschließt. Vor Ihrem Ja liest Datapavan nichts von der
Aufzeichnung, und Sie können es in der App jederzeit beenden; die Namen, die es bis dahin hat, bleiben bei ihren
Nutzungen. Dafür behält es Ihre Antwort und ob es die Berechtigung je hatte. Mit „Nichts auf diesem Telefon behalten“
zeigt die Seite einer App nur, was Androids eigene Datenschutzbildschirme jedem zeigen, der das Telefon entsperrt: die
letzten 24 Stunden ab Android 12, nichts unter 10 und 11 und nichts von der Zwischenablage, von deren Lesen Androids
Bildschirme keine Aufzeichnung zeigen. Datapavan Basic aus Google Play fragt nicht nach der Berechtigung.

**Datapavan Advanced behält ab 0.2.0 außerdem:**

- **Ein Verbindungsprotokoll, nur wenn Sie sich entscheiden, eines zu führen.** Sie wählen: nichts behalten, 1, 7 oder
  30 Tage; bis Sie wählen, behält es nichts. Jeder Eintrag enthält die App, wohin sie eine Verbindung aufgebaut hat (die
  Adresse, den Port und den Namen, mit der Angabe, woher Datapavan den Namen kennt), die Bytes in jede Richtung, den
  Zeitpunkt und ob Sie die App in dem Moment benutzt haben, sie mit ihrer Benachrichtigung lief oder keines von beiden.
  Jeder Eintrag ist mit einem Schlüssel für seinen Tag verschlüsselt, den der Schlüsselspeicher von Android schützt; auf einem
  Telefon mit Displaysperre lassen sich frühere Tage nur lesen, solange es entsperrt ist. Tage, die über Ihre Wahl
  hinausgehen, werden mit ihren Schlüsseln gelöscht, und ein Tippen löscht alles. Für Apps, die Sie durch Ihr Tool zum
  Umgehen von Netzsperren senden, behält das Protokoll kein Ziel, es sei denn, Sie schalten das ein. Für die
  Verbindungen eines Tools zum Umgehen von Netzsperren, etwa zu seinen Servern oder Bridges, behält es den Zeitpunkt,
  die Bytes und die App, und wohin sich das Tool verbunden hat, nur solange „Protokollieren, wohin sich Apps über Ihr
  Tool, WireGuard oder einen Proxy verbinden“ eingeschaltet ist, oder für ein Tool, das Sie protokollieren wollten. Dann
  wird ab diesem Zeitpunkt protokolliert, wohin sich das Tool für sich selbst verbindet, bis Sie das ausschalten, aber
  nicht, wohin es sich für die Apps verbindet, die Sie durch es senden, soweit Datapavan das erkennen kann: eine
  Verbindung zu einer Adresse, nach der Datapavan das Tool gefragt hat, oder zu einem Namen, den die Namensabfragen von
  Datapavan oder die Verbindung selbst für das Gefragte ergeben haben, in den zehn Sekunden nach der Frage. Was es nicht
  unterscheiden kann, wird als eigene Verbindung des Tools protokolliert: eine Verbindung, die nichts nennt, was
  Datapavan lesen kann, eine, die erst danach geöffnet wurde, und was eine App, die den Proxy des Tools auf dem Telefon
  nutzt, durch ihn sendet, was Datapavan nicht sehen kann. Eine Verbindung eines Tools, deren Namen zu einem bekannten
  Tracker passen, wird vollständig behalten. Als Tool zählt hier eines, das Datapavan an seinem Signaturschlüssel
  erkennt und das neben dem VPN von Datapavan laufen kann (in seinem Proxy-Modus, oder Tor Browser und Briar, die Tor in
  sich tragen), und ebenso das Tool, durch das Sie Apps senden. Solange Datapavan ein von Ihnen gewähltes Tool nicht als
  solches zählt, wartet Ihre Wahl, und seine Verbindungen werden wie die jeder App behalten. Wenn eine App einen eigenen
  Proxy nutzt, behält der Eintrag standardmäßig, dass die App einen Proxy genutzt hat, welche Art, wann, die Angaben,
  die keine Adresse nennen (etwa ob ein Passwort unverschlüsselt gesendet wurde, ob es der Proxy in den Einstellungen
  von Android ist, ob er in Ihrem lokalen Netzwerk liegt und ob Datapavan nicht erkennen konnte, dass es der Proxy
  eines Messengers war), und zu welchen bekannten Trackern die Namen ihrer Verbindung passten (über ihre εxodus-IDs, die
  die Firma eines Trackers nennen, kein Ziel). Nur solange „Protokollieren, wohin sich Apps über Ihr Tool, WireGuard
  oder einen Proxy verbinden“ eingeschaltet ist, oder für eine App, deren Proxy Sie protokollieren wollten, behält er
  auch, wo der Proxy ist (seine Adresse und den Namen, den eine DNS-Antwort ihm gab), worum die App ihn gebeten hat und,
  beim Proxy eines Messengers, den Namen, den ihre Verbindung anstelle ihres Ziels gesendet hat. Wenn Sie wählen, zu
  protokollieren, wohin sich eine App über einen Proxy verbindet, werden die Adresse ihres Proxys und wohin sie gehen
  wollte ab dann wie jede Verbindung protokolliert, bis Sie das ausschalten, aber nicht für den Proxy in den
  Einstellungen von Android, einen Proxy in Ihrem lokalen Netzwerk, den PAC-Proxy von Android oder ein Tool zum Umgehen
  von Netzsperren, das hier als solches zählt. Ein Proxy, den eine PAC-Datei nennt, oder der in den Einstellungen von
  Android, wenn er über einen Namen angegeben ist, kann für den eigenen Proxy der App gehalten und protokolliert werden.
  Was vorher protokolliert wurde, bleibt für die von Ihnen gewählten Tage. Das Passwort eines Proxys behält es nie:
  Datapavan liest darüber hinweg, speichert es nicht und gibt nur an, dass eines unverschlüsselt gesendet wurde. Die
  Einträge einer Verbindung, die für den Proxy eines Messengers gehalten wird, warten zehn Minuten im Arbeitsspeicher,
  bevor sie geschrieben werden, damit eine, die Datapavan in dieser Zeit berichtigt, richtig geschrieben wird. Eine
  Anfrage, die eine App an den Proxy in den Einstellungen von Android sendet, so geschrieben wie für einen Proxy, wird
  wie der eigene Proxy einer App behalten: ihre Art und die Angaben, nicht die Adresse des Proxys, solange dieser
  Schalter aus ist. Ebenso UDP einer App an das Relay ihres eigenen SOCKS5-Proxys an dessen eigener Adresse, solange
  die Verbindung offen ist, auf der der Proxy das `UDP ASSOCIATE` der App angenommen hat, für bis zu 16 solcher
  Verbindungen einer App gleichzeitig; ein Relay an einer anderen Adresse behält seine Adresse. Wenn die
  Tracker-Blockierung eine Verbindung abgelehnt hat, steht das in ihrem Eintrag, mit dem Namen des Softwarepakets des
  Trackers (zum Beispiel `com.google.firebase:firebase-analytics`), der einen Tracker nennt, nie ein Ziel, und das wird
  behalten, gleich was der Schalter für Ihr Tool sagt. Eine Verbindung, die Datapavan über den eigenen Proxy Ihres
  Netzwerks aufgebaut hat (siehe „Womit sich Datapavan Advanced verbindet“), wird wie jede direkte behalten, mit ihrem
  Ziel und dessen Namen, und als über diesen Proxy gegangen markiert. Ihr Eintrag behält nie die Adresse des Proxys,
  seine Antwort oder warum der Proxy genutzt wurde.
- **Der jüngste Datenverkehr jeder App, für die Ansicht „Now“,** nur im Arbeitsspeicher. Er verschwindet, wenn die
  Firewall beendet wird. Wo der eigene Proxy einer App ist (seine Adresse, sein Name und sein Netzwerk, beim Proxy eines
  Messengers der Name, den ihre Verbindung gesendet hat), wird dort angezeigt, nur im Arbeitsspeicher, solange die
  Verbindung offen ist und zehn Minuten nach ihrem Ende, gleich was „Protokollieren, wohin sich Apps über Ihr Tool,
  WireGuard oder einen Proxy verbinden“ sagt. Ebenso, wohin sich ein Tool zum Umgehen von Netzsperren verbindet, für
  sich selbst oder für die Apps, die es nutzen, darunter die Apps, die Sie durch es senden: seine Server, seine Bridges
  und die Orte, die es für diese Apps direkt erreicht. Wer „Now“ in dieser Zeit öffnet, kann sie sehen. Wohin die App
  über den Proxy gehen wollte, wird nur angezeigt, solange dieser Schalter eingeschaltet ist, oder für eine App, die Sie
  so protokollieren wollten. „Now“ zeigt auch den Proxy, der in den Einstellungen von Android selbst festgelegt ist,
  solange einer festgelegt ist, und ob Datapavan Apps über den eigenen Proxy Ihres Netzwerks leitet. Was Datapavan über
  diesen Proxy erfährt, etwa ob er jetzt zuerst genutzt wird oder nach einem Passwort gefragt hat, bleibt nur im
  Arbeitsspeicher. Um die eigenen Verbindungen von Telegram, WhatsApp und Signal von denen ihrer Proxys zu
  unterscheiden, notiert es außerdem im Arbeitsspeicher, bis die Firewall beendet wird (und über die eigenen Neustarts
  des Tunnels hinweg, die es weitergeben): wann sich jede von ihnen zuletzt mit dem Netzwerk ihres Herstellers verbunden
  hat, was zehn Minuten lang zählt; die Namen, die Telegram und WhatsApp über Datapavan nachgeschlagen haben, als
  Hashes, die sich nicht zurücklesen lassen, jeweils eine Stunde lang; und wann Signal zuletzt den Server einer Zahlung
  oder eines Debug-Protokolls erreicht hat, was zehn Minuten lang zählt. Nichts davon wird irgendwo geschrieben. Bei
  eingeschalteter Tracker-Blockierung zählt es außerdem im Arbeitsspeicher, wie viele Namensabfragen und Verbindungen
  die Blockierung für jede App und jeden Tracker gestoppt hat, und seit wann. Ab 0.2.2 behält „Now“ außerdem im
  Arbeitsspeicher, wann Apps ohne das VPN waren, wie lange und warum. Ab 0.3.0 fragt es Android außerdem, wie viel jede
  App über WLAN und mobile Daten gesendet und empfangen hat: wenn das VPN startet oder stoppt, wenn Sie ändern, welche
  Apps Sie ausschließen, und einmal pro Minute, solange „Now“ geöffnet und eine App ausgeschlossen ist. Es vergleicht
  das mit dem, was das VPN für jede App übertragen hat, und so kann „Now“ sagen, wie viel jede App, die Sie
  ausgeschlossen haben, gesendet und empfangen hat, während das VPN lief, und wie viel, mindestens, alle anderen Apps
  zusammen in einer Zeit ohne das VPN gesendet und empfangen haben, ohne eine von ihnen zu nennen. Diese Summen und was
  Android für sie geantwortet hat, sind nur im Arbeitsspeicher und verschwinden spätestens, wenn der Netzwerkteil von
  Datapavan endet. Und „Now“ fragt Android für die Apps, die es zeigt, ob sie mit dem Telefon geliefert wurden und
  welche App sie zuletzt installiert oder aktualisiert hat; die Antwort behält es im Arbeitsspeicher, solange die
  Ansicht offen ist. Ab 0.3.0 behält es außerdem im Arbeitsspeicher für jede App und jedes Ziel, wie viel gesendet
  wurde, während die App im Hintergrund war und während ihre Benachrichtigung angezeigt werden konnte, damit „Now“ sagen
  kann, wie viel an jede Art von Ziel ging, etwa an Analyse- oder Werbetracker; und für jede Sekunde, wie viele
  Netzwerkpakete jede App gesendet hat und wie viele davon klein waren, damit „Now“ sagen kann, dass eine App immer
  weiter gesendet hat, wie lange und wie schnell. Es zählt außerdem für jede App und die letzten 15 Minuten, zu wie
  vielen Zielen sie Verbindungen hatte, wie oft auf etwas, das auf einer Verbindung ankam, sofort etwas folgte, das auf
  einer anderen hinausging, und wie viele Arten verschlüsselter Begrüßungen gleichzeitig offen waren: Ziele und
  Begrüßungen nur als Codes, die mit einem zufälligen Schlüssel erzeugt wurden, und keine dieser Zählungen wird jemandem
  angezeigt oder irgendwo geschrieben. Wenn Sie ein Verbindungsprotokoll 7 Tage oder länger behalten, stellt der Verlauf
  einer App die Tage der App im Arbeitsspeicher nebeneinander, und bei 30 Tagen markieren er und „Now“ manche davon; was
  von früheren Tagen gelesen wurde, verschwindet, wenn der Bildschirm ausgeht. Und es behält im Arbeitsspeicher für jede
  App und jedes Ziel, wann auf den Verbindungen der App ein kleiner Austausch stattfand, während sie nicht auf Ihrem
  Bildschirm war, mit dessen Größe, und wann jede App zuletzt auf Ihrem Bildschirm war, ihre Benachrichtigung anzeigen
  konnte oder einen Dienst ausführte, damit „Now“ sagen kann, dass eine App eine Verbindung offen gehalten hat, wie
  lange, bis wann und in welchem Rhythmus. Bei Apps, deren Ziele nicht aufgeführt sind, tut es das für jede Verbindung,
  ohne Ziel; bei einem Tool zum Umgehen von Netzsperren nie. Was endete, während der Bildschirm aus war, bleibt, bis der
  Bildschirm das nächste Mal ausgeht. Nur unter Android 10 behält es außerdem im Arbeitsspeicher, wann Android zuletzt
  eine Änderung bei einer von vier Arten des Zugriffs einer anderen App gemeldet hat, die es dort keine App lesen lässt
  (Einblenden über anderen Apps, Zugriff auf Nutzungsdaten, Installieren unbekannter Apps und das Starten eines VPN),
  bis Sie die Seite von Android angesehen haben oder das VPN stoppt. Nichts davon wird irgendwo geschrieben.
- **Das Sensorprotokoll** (ab 0.3.0): wann das Mikrofon oder eine Kamera in Gebrauch war, nach dem, was Android jeder
  App mitteilt, ohne die App zu nennen; die Audioquelle, ob Android der Aufnahme Stille gab, ob ein Anruf lief, ob der
  Bildschirm an und das Telefon gesperrt war, und die Apps, die aufgenommen haben könnten, erschlossen aus dem, was auf
  dem Bildschirm war, und welche Dienste liefen (oder die App, die Androids Aufzeichnung nennt, mit der Berechtigung
  oben). Unter Android 10 und 11 sagt Android Datapavan Advanced auch, wann ein Telefonanruf klingelt, läuft oder
  endet, ob nun aufgenommen wird oder nicht, nie die Nummer. Im Arbeitsspeicher für die Ansicht „Now“, 24 Stunden
  lang; dort behält eine Nutzung, die durch einen der eigenen Anrufe Ihres Telefons begann oder endete, diese Zeit
  eine Stunde lang nach dem Anruf. Wenn Sie ein Verbindungsprotokoll führen, auch darin, verschlüsselt wie seine
  Einträge, für die gewählten Tage: jede Nutzung des Mikrofons oder einer Kamera mit ihren Zeiten und Apps, darunter
  auch ein Anruf über eine App wie WhatsApp. Eine Nutzung, die einer der eigenen Anrufe Ihres Telefons (über Ihren
  Mobilfunkanbieter, auch per WLAN-Telefonie) berührt hat, hat dort keine Zeit. Ein einziger Eintrag für jeden Tag
  sagt nur, wie viele solche Nutzungen es während Anrufen gab und wie viele Minuten lang, welche Apps aufgenommen
  haben könnten, mit ihren Minuten in groben Stufen, und was noch in Gebrauch war, als der Tag endete; und von jeder
  dieser Apps, ob sie eine Bedienungshilfe eingeschaltet hatte, der Assistent des Telefons war oder die Tastatur war.
  Wo Androids Aufzeichnung für eine solche Nutzung nur eine App hatte, mit der Berechtigung oben, ist es allein diese
  App. Ein Tag, an dem das VPN von Datapavan weniger als sechs Stunden lief, hat keinen solchen Eintrag; nach einem
  Absturz beginnt die Zählung von vorn, und was davor war, steht in keinem solchen Eintrag; und bei einem Protokoll von
  einem Tag gibt es gar keinen. Das Sensorprotokoll zeigt also nicht, wann Sie einen Telefonanruf
  hatten; nur eine App, die in Stücken mit Pausen dazwischen aufnimmt, kann eine Lücke lassen, wo einer war. Das
  übrige Verbindungsprotokoll kann es zeigen: Es behält, wann sich jede App verbunden hat, und Ihre Telefon-App oder
  die Google Play-Dienste können sich verbinden, wenn Sie anrufen oder angerufen werden; und auch eine App im Eintrag
  eines Tages, die an diesem Tag nur einmal geöffnet war, kann es dadurch zeigen, wann sie sich verbunden hat. Mit
  „Nichts auf diesem Telefon behalten“ nur die seit dem letzten Einschalten des Bildschirms, im Arbeitsspeicher, und
  nichts, während der Bildschirm aus ist.
- **Ein Basiswert für jede App, nur wenn Sie ihn einschalten** (aus, bis Sie es tun; nie mit „Nichts auf diesem
  Telefon behalten“): höchstens zehn Zahlen pro App, das Meiste, was sie an einem Tag im Hintergrund gesendet hat,
  insgesamt und an jede Art von Ziel, für etwa die letzten 30 Tage, und noch einmal so viele für die 30 davor. Für
  heute, bis der Tag endet, zehn weitere für das, was sie im Hintergrund gesendet hat, und zehn für das, was
  vielleicht dazugehört: was sie gesendet hat, während Datapavan nicht erkennen konnte, ob Sie sie benutzt haben, oder
  an ein Ziel, das keine Verbindung genannt hat. Ohne Uhrzeit und ohne Ziel, nur mit dem Datum, an dem jeder dieser
  Zeiträume begonnen hat, wie viele Tage gezählt haben, wie viele Stunden des heutigen Tages zählen, bis zu sechs, und
  seit wann jede Art von Ziel zählt, wo sich die Tracker-Liste geändert hat; und bei einer App, die in die Firewall
  zurückgekommen ist, bei der ein Tracker blockiert war oder deren Ziele nicht gespeichert wurden, wie viele der
  nächsten sieben Tage, die zählen, noch fehlen. Die älteren 30 Tage werden gelöscht, wenn die neueren vorbei sind,
  und „Neu beginnen“ löscht alles. Der Basiswert ist verschlüsselt mit einem Schlüssel, der sich nur bei entsperrtem
  Telefon öffnet, und dient dazu, dass „Now“ sagen kann, wann eine App mehr gesendet hat als an den Tagen davor.
- **Das Widget auf dem Startbildschirm, nur wenn Sie eines dorthin legen** (ab 0.3.0; nie mit „Nichts auf diesem
  Telefon behalten“): Datapavan behält nichts dafür, aber Ihr Startbildschirm ist eine andere App und bekommt, was das
  Widget zeigt, ebenso wie jeder, der auf das Telefon schaut: ob das VPN von Datapavan an ist, wie viele Apps, die Sie
  nicht benutzt haben, Daten gesendet haben, und wie viel. Es nennt keine App.
- **Die Tage mit einer Markierung, nur wenn Sie den Hinweis Markierungen zählen lassen** (ab 0.3.0, aus, bis Sie es
  tun; nie mit „Nichts auf diesem Telefon behalten“): 28 Tage lang, an welchen Tagen eine App dafür markiert wurde,
  dass sie weit mehr als zuvor gesendet hat, damit der Hinweis diese App weglassen oder aufhören kann, Markierungen zu
  zählen. Ein älterer Tag wird auch gelöscht, während das VPN aus ist: etwa alle sechs Stunden, wenn Sie ein
  Verbindungsprotokoll führen und das Telefon seitdem nicht neu gestartet wurde, sonst, wenn der Netzwerkteil von
  Datapavan das nächste Mal startet. Auf einem gesperrten Telefon, das die Datei nicht öffnen kann, wird sie 28 Tage,
  nachdem der letzte Tag hineingeschrieben wurde, ganz gelöscht. Sie ist verschlüsselt wie der Basiswert, und das
  Löschen des Protokolls löscht auch sie.
- **Zum Vergleichen der Tage einer App, im Verbindungsprotokoll** (ab 0.3.0, nur wenn Sie es 7 Tage oder länger
  behalten): für jeden Tag, der vorbei ist, die Summen jeder App an diesem Tag nach Art des Ziels, mit dem, was
  vielleicht an jede Art gegangen ist, und welche Tracker in der App blockiert wurden; sie werden aus ihren Einträgen
  gebildet und verschwinden mit ihnen. Wenn Sie das Protokoll 30 Tage lang behalten, enthält es auch, wie viele volle
  Stunden eines Tages das VPN von Datapavan lief und erkennen konnte, welche App in Gebrauch war, nicht welche
  Stunden, und dass eine App an diesem Tag in die Firewall zurückgekommen ist. All das ist verschlüsselt wie die
  Einträge und verschwindet mit seinem Tag.
- **Die Einstellungen Ihres Tools zum Umgehen von Netzsperren:** ob Apps durch das Tool gehen und welche, Host und Port
  des Tools sowie der Benutzername und das Passwort, die Datapavan dafür erstellt hat und die mit einem Schlüssel
  verschlüsselt sind, den der Schlüsselspeicher von Android schützt. Seit 0.2.0 besteht der Benutzername aus 12 zufälligen
  Buchstaben und Ziffern, die zusammen mit dem Passwort erstellt werden, damit die Einstellungen Ihres Tools, in die Sie
  beides eingeben, Datapavan nicht nennen; ein vorher erstelltes Passwort behält den Namen `datapavan`.
- **„Apps über diesen Proxy leiten“, wenn Sie es einschalten** (aus, bis Sie es tun): für den Proxy jedes Netzwerks,
  den Sie gewählt haben, die Art des Netzwerks (etwa WLAN oder mobil) sowie Host und Port des Proxys, nie den Namen des
  Netzwerks, bis Sie es ausschalten oder bis Datapavan diesen Proxy 90 Tage lang in den Einstellungen keines Netzwerks
  gesehen hat.
- **Die Apps, die Sie von der Firewall ausschließen,** die dann ohne die Firewall ins Internet gehen: ihre Namen,
  bis Sie sie wieder einbeziehen. Die Anfragen einer ausgeschlossenen App über den PAC-Proxy von Android, falls eine
  PAC-Datei festgelegt ist, kommen unter dem eigenen Namen dieses Proxys in die Firewall zurück und werden dort
  angezeigt und aufgezeichnet.
- **Die Einstellungen der Tracker-Blockierung, wenn Sie sie einschalten** (aus, bis Sie es tun): ob sie eingeschaltet
  ist, ob sie Browser und die eigenen Namensabfragen Ihres Tools einschließt, wann eine Pause endet, und die Apps und
  Tracker, die Sie zugelassen haben, nach dem Paketnamen der App und dem Host des Trackers, mit dem Ende jeder
  Zulassung. Um bei einigen Hosts, die sowohl Tracking als auch der eigenen Anmeldung einer App dienen, zu erkennen,
  welches von beiden eine App nutzt, liest sie die Ergebnisse der Tracker-Suche, die bereits auf dem Telefon
  gespeichert sind. Mit „Nichts auf diesem Telefon behalten“ bleiben diese Einstellungen hinter dem eigenen Code von
  Datapavan Advanced, und nichts von der Blockierung wird aufgezeichnet. Eine Löschung entfernt sie, bei laufendem VPN
  erst, wenn es stoppt. Die Ergebnisse der Suche werden dann nicht auf dem Telefon behalten, daher hält die Firewall
  ihre eigene Kopie davon im Arbeitsspeicher, für die jetzt installierten Apps, nie irgendwo geschrieben, bis das VPN
  stoppt; bis Ihre Apps geprüft sind, werden die Tracker, die die Firewall nur in Apps mit geprüftem Code blockiert,
  nicht blockiert, und der Abschnitt dazu sagt das.
- **Der eigene Code von Datapavan Advanced, wenn Sie einen festlegen** (nötig mit „Nichts auf diesem Telefon
  behalten“): nie der Code selbst, nur ein Wert, der ihn prüft, erstellt mit einem Schlüssel, den die sichere Hardware
  des Telefons verwahrt, sowie die Zahl der falschen Versuche und nach welcher Zeit sich Advanced sperrt, wenn Sie es
  verlassen.
- **Die Apps, deren Proxys Sie protokollieren wollten, und die Tools zum Umgehen von Netzsperren, deren eigene
  Verbindungen Sie protokollieren wollten, falls Sie welche wählen:** der Paketname von jedem und wann es zuerst
  installiert wurde, nie etwas von seinen Verbindungen, damit eine erneut installierte App oder eine andere App, die
  Android später mit ihr zusammen zählt, nicht aufgrund Ihrer früheren Wahl protokolliert wird. Die Wahl für ein Tool
  bleibt erhalten, solange Datapavan es nicht als Tool zählt, und wirkt wieder, sobald es das tut. Datapavan Advanced
  listet sie hinter seinem eigenen Code auf, jeweils mit einer Möglichkeit, das Protokollieren zu beenden. Mit „Nichts auf diesem Telefon
  behalten“ werden sie nur im Arbeitsspeicher behalten, verschwinden, wenn sich der Bildschirm ausschaltet, und
  verschwinden bei einer Löschung; und nichts von ihnen wird protokolliert, da das Protokoll nichts behält: sie ändern
  bis dahin nur, was „Now“ anzeigt.
- **Die Einführung und die Einrichtungs-Checkliste von Datapavan Advanced:** welche Schritte der Einführung Sie
  durchlaufen haben und ob Sie die Zusammenfassungs-Benachrichtigung gewählt haben und, ab 0.3.0, ihre Zeile zum
  Mikrofon und zu den Kameras, den Hinweis auf deren Nutzungen und das Mitzählen der Markierungen in diesem Hinweis,
  jeweils aus, bis Sie sie einschalten; und, wie das VPN von Datapavan sie zuletzt gelesen hat, während es lief: ob das
  durchgehend aktive VPN von Android und dessen Blockierung von Verbindungen ohne VPN eingeschaltet waren, der Zähler
  der Neustarts des Telefons bei diesem Lauf (um sagen zu können, dass das VPN nach einem Neustart aus bleibt), ob
  Android es zuletzt für eine andere VPN-App oder über seine Einstellungen beendet hat (damit die Kachel nachfragt,
  bevor sie es wieder startet), wie oft hintereinander es nach dem Ende seines Prozesses von selbst zurückgekommen ist,
  die kleinste Paketgröße, die ein Netzwerk in jedem seiner letzten zwei Läufe erlaubte, ohne etwas, das ein Netzwerk
  nennt, ob Android die Bitte von Datapavan angenommen hat, das VPN wieder zu starten, falls es stoppt, und ob die
  beiden Kacheln in den Schnelleinstellungen hinzugefügt sind. Unter Android 10 auch, wie viele Male Android seit seinem
  letzten Start gefragt wurde, zu welcher App eine Verbindung gehört, wie viele Male das an einem Tag sind, von wann bis
  wann Datapavan gezählt hat, wie lange niemand gezählt hat, wann das Telefon gestartet wurde, was Ihnen dazu gesagt
  wurde und ob der Fehler dahinter im Code des Telefons selbst steckt, mit der Version des Systems, in der das gelesen
  wurde. Das zeigt, wann das VPN zuletzt lief. Nichts über irgendeine App. Die Zusammenfassungs-Benachrichtigung wird,
  wenn Sie sie gewählt haben, auf dem Telefon aus dem errechnet, was „Now“ im Arbeitsspeicher hält, sagt nur, wie
  viele Apps wie viel gesendet haben oder wie viel ohne App-Namen gesendet wurde, und Datapavan behält sie nirgends;
  wo der Benachrichtigungsverlauf von Android eingeschaltet ist, behält Android sie dort 24 Stunden lang, wie jede
  Benachrichtigung. Ab 0.3.0 sagt sie, wenn Sie das einschalten, fünf Minuten lang, nachdem Sie das Telefon entsperrt
  haben, auch, wie lange das Mikrofon und die Kameras höchstens in Gebrauch waren, während der Bildschirm aus war; und
  ein Hinweis, wenn Sie ihn einschalten, sagt, wie viele solche Nutzungen es zum Ansehen gibt, in einer einzigen Zahl
  mit den Apps, die eine Markierung haben, wenn Sie ihn auch diese zählen lassen. Die Nutzungen kommen aus dem
  Sensorprotokoll im Arbeitsspeicher. Weder die Zusammenfassung noch der Hinweis nennt eine App oder sagt etwas über
  Ihre Telefonanrufe: Eine Nutzung, die während eines Anrufs oder kurz davor oder danach begann oder endete, ist dann
  nicht darin: Der Hinweis zählt sie erst Stunden später, die Zusammenfassung nur, wenn sie während des Anrufs begann
  und Stunden später noch läuft, und keiner von beiden zählt eine, die während Anrufen sowohl begann als auch endete.
  Wer das Telefon entsperrt, kann sie lesen, ebenso die Apps, denen Sie erlauben, Ihre Benachrichtigungen zu lesen. Mit
  „Nichts auf diesem Telefon behalten“ gibt es keines von beiden.
- **Wie diese Einstellungen gespeichert werden:** die Einstellungen Ihres Tools zum Umgehen von Netzsperren, „Apps über diesen Proxy leiten“, die Apps, die
  Sie ausschließen, die Einstellungen der Tracker-Blockierung, die Apps und Tools, die Sie protokollieren wollten, wie Apps, die direkt gehen, Namen
  nachschlagen, und der eigene Zustand des VPN aus dem Punkt oben (die VPN-Einstellungen von Android, wie es sie zuletzt gelesen hat, der Neustart, in dem es
  lief, ob ein anderes VPN oder Sie seinen Platz eingenommen haben, seine Zählungen und die hinzugefügten Kacheln; die Schritte der Einführung und die Wahl
  der Zusammenfassung bleiben in einer eigenen, unverschlüsselten Datei, die nichts über irgendeine App sagt) werden zusammen in einer Datei gespeichert,
  verschlüsselt mit dem Schlüssel, unter dem auch gespeichert ist, welche Apps durch jede WireGuard-Konfiguration gehen: Der Schlüsselspeicher von Android
  verwahrt ihn, er öffnet sich auch, während das Telefon gesperrt ist, und die Datei wird nie gesichert oder auf ein anderes Telefon übertragen. Eine Kopie
  der Dateien des Telefons zeigt nichts davon, es sei denn, wer sie erstellt hat, kann auf diesem Telefon Code als Datapavan Advanced ausführen. Geht dieser
  Schlüssel jemals verloren, etwa nachdem der Schlüsselspeicher des Telefons zurückgesetzt wurde, verschwinden diese Einstellungen: Datapavan hält jede App
  zurück und sagt das in einer Benachrichtigung, die nichts nennt, bis Sie auf seinem Bildschirm wählen.
- **Die WireGuard-Konfigurationen, die Sie hinzufügen,** höchstens acht: der Text jeder Konfiguration, der ihren
  privaten Schlüssel und ihren Server enthält, und der Name, den Sie ihr gegeben haben, verschlüsselt mit einem
  Schlüssel, den der Schlüsselspeicher von Android verwahrt (im separaten Sicherheitschip des Telefons, wo es einen hat), in
  einem Speicher, der nie gesichert oder auf ein anderes Telefon übertragen wird. Daneben, ebenfalls verschlüsselt, mit
  einem Schlüssel, der sich auch öffnet, während das Telefon gesperrt ist: welche Apps durch jede gehen, welche die
  Standardkonfiguration ist und ob ihre Apps Ihr lokales Netzwerk direkt erreichen. Mit „Nichts auf diesem Telefon
  behalten“ kommen die Konfigurationen unter einen zweiten Schlüssel, der sich nur öffnet, solange das Telefon
  entsperrt ist: Startet Datapavan neu, während das Telefon gesperrt ist, warten ihre Apps, bis Sie es entsperren, und
  eine Benachrichtigung, die keine Konfiguration nennt, sagt das. Das Entfernen einer Konfiguration löscht ihren Text
  und Namen; wenn Sie gewählt haben, dass ihre Apps warten, bleiben deren Namen, bis Sie ihnen einen anderen Weg geben.
  Ein Foto eines QR-Codes, das die Kamera des Telefons für Datapavan aufnimmt, wird gelöscht, sobald es gelesen ist,
  auch wenn es keinen Code enthält oder Sie abbrechen; ein Bild, das Sie aus Ihrer Galerie wählen, bleibt dort, und
  Datapavan weist darauf hin, dass es den Schlüssel der Konfiguration enthält.

## Datapavan Basic kann keine Netzwerkverbindungen öffnen

Datapavan Basic fordert in keiner Version die Berechtigung INTERNET an, daher verhindert Android selbst, dass sie
Netzwerkverbindungen öffnet. Der Build schlägt fehl, wenn eine Komponente versucht, diese Berechtigung hinzuzufügen.
Wie jede App kann sie trotzdem Informationen an eine andere App übergeben, wenn Sie sie darum bitten, zum Beispiel
wenn Sie einen Link öffnen.

Was Android selbst tut, liegt außerhalb der Kontrolle von Datapavan. Auf Telefonen mit Googles Diensten kann Play Protect Google Informationen über die Apps geben, die Sie aus beliebigen Quellen installieren, auch über Datapavan, und ihm eine unbekannte App zur Prüfung senden. Einen Teil davon können Sie in den Einstellungen von Play Protect im Play Store ausschalten. Auch die Hardware-Prüfung von Datapavan kann Android dazu bringen, Google zu kontaktieren: Auf Telefonen, die ihre Attestierungsschlüssel vom Provisioning-Server von Google beziehen, bittet eine Prüfung, die keine mehr vorfindet, Android um weitere (Android 13 benachrichtigt den Provisioning-Dienst, und ab Android 14 wendet sich der Schlüsselspeicher an ihn), und Android lädt sie über seine eigene Verbindung. Datapavan selbst sendet nichts.

## Womit sich Datapavan Advanced verbindet

Datapavan Advanced leitet ab 0.2.0 den Datenverkehr Ihrer Apps dorthin weiter, wohin sie ihn senden, durch die
Firewall auf dem Telefon; nichts davon geht an uns. Von sich aus schlägt es die Namen nach, nach denen Apps fragen,
die direkt gehen. Standardmäßig nutzt es Oblivious DoH: Jede Anfrage wird auf dem Telefon für einen Resolver (das
„Ziel“) verschlüsselt und über ein Relay gesendet, das ein anderer Betreiber in einem anderen Land betreibt. Das Relay
sieht Ihre Adresse, aber nicht die Anfrage; das Ziel sieht die Anfrage, aber nicht Ihre Adresse. Die vorgegebenen
Relays und Ziele sind das Relay von Numa in Deutschland mit dem Ziel von Cloudflare in den Vereinigten Staaten sowie
das Relay von crypto.sx auf Fastly mit dem Ziel von dnscry.pt in Deutschland; Sie können sie in Datapavan Advanced
sehen und ändern. Wenn das erste Paar langsam antwortet, fragt Datapavan auch das zweite, sodass beide Ziele diesen
Namen sehen können. Wenn keines der beiden Paare antwortet, geht die Anfrage auf demselben Weg durch Ihr Tool zum
Umgehen von Netzsperren, wenn es eingeschaltet ist: Das Tool kann sie nicht lesen. Antwortet auch das nicht oder ist
kein Tool eingeschaltet, fragt Datapavan andere Resolver direkt und verschlüsselt: zuerst die Betreiber der Ziele
selbst (standardmäßig Cloudflare und dnscry.pt), dann die Resolver seiner Liste, die nichts filtern. Jeder davon sieht
Ihre Adresse und die Namen. „Strikter Modus“ verhindert das nicht; der Bildschirm „Netzwerk“ nennt den Resolver,
solange es andauert. Stattdessen können Sie einen verschlüsselten Resolver aus einer Liste wählen, jeweils mit
Betreiber, Land, was er nach eigener Aussage protokolliert und was er blockiert, oder einen eigenen angeben, den
Datapavan mit einer Anfrage testet, bevor es ihn behält; dieser Resolver sieht dann Ihre Adresse und die Namen. Wenn
der gewählte Resolver nicht antwortet, nutzt Datapavan Oblivious DoH und dann die anderen, es sei denn, Sie haben „Nur
dieser Resolver“ eingeschaltet. Wenn keiner davon in Ihrem Netzwerk antwortet, nutzt Datapavan den DNS-Resolver Ihres
Netzwerks, der die Namen sehen kann; Datapavan sagt das, solange es andauert. Es nutzt ihn auch etwa neun Sekunden
lang beim Start oder nach einem Netzwechsel, wenn das Netzwerk die Relays blockiert, während Ihr Tool eingeschaltet,
aber ohne Verbindung ist. Wenn „Strikter Modus“ eingeschaltet ist, nutzt es ihn nie. Namen Ihres eigenen Netzwerks
(ein Drucker, ein Router) gehen immer an den Resolver Ihres Netzwerks, und ein Name unter der eigenen Domain Ihres
Netzwerks geht nur dann dorthin, wenn das Internet ihn nicht kennt. Datapavan führt keine Liste der Namen, die Apps
nachschlagen, abgesehen vom Verbindungsprotokoll, wenn Sie eines führen; Antworten behält es bis zu einem Tag lang im
Arbeitsspeicher. Resolver ändern ihre Schlüssel etwa täglich, daher holt Datapavan beim Start zuerst den aktuellen
Schlüssel des ersten Resolvers. Dieser Resolver sieht dann Ihre Adresse, aber keine Anfrage, und könnte vermuten, dass
die Namen, die ein Relay Augenblicke später bringt, von Ihnen sind. Stattdessen sieht er die Adresse Ihres Tools zum
Umgehen von Netzsperren, wenn es eingeschaltet ist und den Schlüssel innerhalb einer Sekunde bringt. Die ersten Namen
warten auf den Schlüssel und gehen nach höchstens 3,4 Sekunden zum nächsten verschlüsselten Weg weiter. Andere
Schlüssel und solche, die sich seitdem geändert haben, werden Minuten später geholt, oder sofort, wenn Namen sie
brauchen. Wenn ein Resolver länger als eine Sekunde für eine Antwort braucht, fragt Datapavan ihn auf demselben Weg
auch nach der Liste der Root-Server des Internets, um zu erfahren, ob dieser Weg noch funktioniert. Diese Anfrage ist
auf jedem Telefon gleich und enthält keinen Namen, den Ihre Apps nachgeschlagen haben.

Ab 0.3.0 können Sie „Only Oblivious DoH“ einschalten. Solange es an ist, geht ein Name, den Datapavan nachschlägt, per
Oblivious DoH, direkt oder über Ihr Tool, oder bekommt keine Antwort: Es fragt keinen der anderen Resolver oben und
auch nicht den Ihres Netzwerks, außer nach Namen des Netzwerks, in dem Sie sind. Das gilt auch für die Namen der
Server Ihres Tools und Ihrer WireGuard-Server, und unter Android 10 für die Namensabfragen aller Apps, auch die der
Apps in einer WireGuard-Konfiguration. Auf einem Android 10, bei dem Datapavan nicht mehr fragen kann, zu welcher App
eine Verbindung gehört, oder es bald nicht mehr kann, gilt es bei eingeschaltetem Tool nicht: Die eigenen Namensabfragen
des Tools gehen an den Resolver Ihres Netzwerks, und später gehen die aller Apps durch Ihr Tool, wie unten gesagt.
Solange es an ist, schlägt Datapavan den Namen eines Proxys nicht nach, den die Einstellungen von Android für das ganze
Telefon festlegen. Der Zielserver könnte weiterhin raten, wie oben gesagt. Wenn Sie auf „Eine Stunde lang andere
verschlüsselte Wege nutzen“ tippen, gehen die Namen wieder an diese anderen Resolver, verschlüsselt, und jeder sieht
Ihre Adresse und die Namen; das endet nach einer Stunde oder früher, sobald Oblivious DoH antwortet oder sich das
Netzwerk ändert, und eine Benachrichtigung sagt das in der Zwischenzeit, aber nicht mit „Nichts auf diesem Telefon
behalten“, womit es auch endet, wenn der Bildschirm ausgeht. Manche Namensabfragen gehen nie über Datapavan, mit diesem
Schalter oder ohne ihn: die von Apps, die Sie ausgeschlossen haben, die von Apps, die einen eigenen DNS-Server fragen,
und Androids eigene Prüfung des Netzwerks; und wenn Androids Privates DNS auf einen Anbieter eingestellt ist, gehen die
Namen aller Apps an diesen Anbieter, dessen eigenen Namen Android über Datapavan nachschlägt.

Ist dieser Schalter an und Privates DNS auf einen Anbieter eingestellt, fragt Datapavan, solange Namen keine Antwort
bekommen, einmal pro Minute über ein Relay nach der Liste der Root-Server des Internets, wie oben gesagt, solange der
Bildschirm an ist, damit die Namen bald nach den Relays wiederkommen. Fehlt der Schlüssel des Resolvers, holt es ihn
zuerst.

Wenn Sie Apps durch Ihr Tool zum Umgehen von Netzsperren senden, gehen ihre Namensabfragen an das Tool, und ihre
übrigen DNS-Anfragen gehen auf denselben verschlüsselten Wegen durch das Tool, sodass der Resolver die Adresse des
Tools sieht, nicht Ihre. Android 10 sagt nicht, zu welcher App eine Namensabfrage gehört, daher gehen die
Namensabfragen aller Apps über den verschlüsselten Weg von Datapavan und, wenn dieser nicht antwortet, über Ihr Tool.
Nur die eigenen Servernamen Ihres Tools können unverschlüsselt an das Netzwerk gehen, wenn sonst nichts antwortet. Auf
einem Android 10, bei dem Datapavan nicht mehr fragen kann, zu welcher App eine Verbindung gehört, gehen bis zum
Neustart des Telefons die neuen Verbindungen aller Apps durch Ihr Tool, und die eigenen Namensabfragen des Tools gehen
an den Resolver Ihres Netzwerks. Dorthin gehen sie schon einige Zeit, bevor Datapavan die Möglichkeit zu fragen verliert, nämlich sobald es das Tool zur Vorbereitung aus seinem VPN genommen hat. Ist auch eine WireGuard-Konfiguration in Benutzung oder
blockiert Android Verbindungen ohne VPN, haben die Apps im VPN von Datapavan bis zum Neustart des Telefons keine
Verbindung. Apps, die Sie ausgeschlossen haben, gehen weiter direkt, sofern Android das nicht blockiert. Datapavan sagt
das vorher.

Wo das Netzwerk, in dem Sie sind, in seinen eigenen Einstellungen einen Proxy nennt (den eines WLANs oder den
APN-Proxy eines Mobilfunknetzes) und eine App, die direkt geht, sich nicht direkt verbinden kann, verbindet Datapavan
Advanced sie über diesen Proxy, wie Android es für Apps ohne Datapavan täte. Dieser Proxy ist eine Einstellung, die
auf diesem Telefon für dieses Netzwerk gespeichert ist, festgelegt von Ihnen, von dem, der das Telefon verwaltet, oder
von jemandem, der es hatte, und er kann ein Dienst außerhalb Ihres Netzwerks sein. Datapavan bittet ihn, sich mit der
Adresse und dem Port zu verbinden, nach denen die App gefragt hat (ein HTTP-`CONNECT`), ohne `User-Agent` oder einen
anderen Header, der Datapavan oder die App nennt, und nie mit einem Passwort. Erst wenn der Proxy eine Adresse
ablehnt, ohne nach einem Passwort zu fragen, fragt Datapavan ihn über einen Namen, und nur über den Namen, den der
Resolver von Datapavan dieser App für diese Adresse gegeben hat, nie über einen, dessen DNS-Antwort Encrypted Client
Hello (ECH) enthielt, das den Namen verborgen halten soll; sobald das funktioniert, fragt es diesen Proxy zuerst über
den Namen. Viele Proxys lehnen diese Anfrage für jeden Port außer 443 (HTTPS) ab. Wo der Proxy sie für einen Port
abgelehnt hat, und nur dann, gibt Datapavan die einfachen HTTP-Anfragen einer App auf diesem Port in der Form an den
Proxy weiter, die Proxys annehmen, mit dem Namen der Website (oder, bei einer Anfrage, die keinen nennt, der Adresse,
mit der sich die App verbunden hat) in der ersten Zeile jeder Anfrage, so wie die eigenen HTTP-Clients von Android sie
ohne Datapavan über einen Proxy senden; nichts anderes, was die App geschrieben hat, ändert sich, außer dem Feld, das
angibt, dass ein Nachrichtenkörper in Teilstücken kommt, das in Kleinbuchstaben geschrieben wird. Dazu liest es die erste Zeile
und die Felder jeder Anfrage im Arbeitsspeicher und behält nur den Namen der Website, den sein Resolver dieser Adresse
gegeben hatte, solange die Verbindung besteht, und im Verbindungsprotokoll, wenn Sie eines führen: nie die Adresse der
Seite innerhalb der Website (ihren Pfad oder ihre Abfrageparameter). Es tut das nur für eine Anfrage, die eine Website nennt, die
der Resolver von Datapavan dieser App für diese Adresse gegeben hat, oder die keine nennt, nie für eine, die ein
Passwort für den Proxy enthält oder einen WebSocket öffnet, und nie für eine Website, die die Tracker-Blockierung
stoppt; die späteren Anfragen dieser Verbindung müssen dieselbe Website nennen. Es merkt sich einen Port, nur im
Arbeitsspeicher und für diesen Proxy, nur wenn der Proxy ihn für mindestens zwei verschiedene Websites innerhalb von
zehn Minuten abgelehnt hat, und dann jeweils für zehn Minuten, damit spätere Verbindungen dorthin sofort diesen Weg
gehen; es vergisst den Port, sobald der Proxy einen Tunnel zu ihm öffnet, und lernt nie einen aus der Ablehnung für
eine einzelne Website oder aus verschlüsselten (HTTPS-)Verbindungen. Der Proxy sieht dann,
wohin sich diese Apps verbinden, die Namen der meisten Websites, die sie öffnen, und was sie unverschlüsselt senden, wie
es ein Netzwerk täte, und er kann diesen Websites die Adresse des Telefons in dem Netzwerk mitteilen, in dem Sie sind,
wie er es ohne Datapavan täte. Er bekommt nie UDP einer App, nichts von einer App, die Sie durch Ihr Tool zum Umgehen
von Netzsperren senden, nichts, was durch eine WireGuard-Konfiguration geht, keine Verbindung zu einer Adresse im
Netzwerk selbst, in dem Sie sind (etwa Ihr Router oder Drucker), nichts an eine Adresse, die seine Einstellungen
ausnehmen, und nichts an einen Namen, den sie ausnehmen, wenn die App diesen Namen über Datapavan nachgeschlagen hat.
Die eigenen Verbindungen eines Tools zum Umgehen von Netzsperren können über die Adresse durch ihn gehen, nie über den
Namen. Ein Proxy auf dem Telefon selbst wird nie genutzt: Er ist meist der lokale Port eines Tools, und „Now“ sagt
das. Unter Android 17 wird ein Proxy in Ihrem lokalen Netzwerk auch dann genutzt, wenn Sie Datapavan nicht erlaubt
haben, Ihr lokales Netzwerk zu erreichen, da Android Datapavan einen solchen Proxy erreichen ließ, als dies getestet
wurde; „Now“ schlägt dann vor, es zu erlauben, falls Apps sich nicht verbinden können. Wenn Sie diesen Proxy als Ihren
eigenen Datenschutz-Proxy eingerichtet haben, leitet der Schalter „Apps über diesen Proxy leiten“ darunter in „Now“ die
TCP-Verbindungen jeder App, die direkt geht, durch ihn, in denselben Grenzen, nicht nur dort, wo eine direkte
Verbindung scheitert. Solange er eingeschaltet ist, geht keine solche Verbindung direkt: Jedes Mal, wenn das Telefon
dem Netzwerk beitritt, wartet eine neue Verbindung bis zu 3 Sekunden, bis Datapavan die Adresse des Proxys gelesen hat,
und geht dann durch ihn; wenn keine seiner Adressen genutzt werden kann oder in dieser Zeit keine kam, scheitert die
Verbindung, und „Now“ sagt das, mit dem Schalter dort zum Ausschalten. Die eigenen Verbindungen Ihres Tools zum Umgehen
von Netzsperren und die einer App, die durch eine WireGuard-Konfiguration geht, warten nicht. Die eigenen
Namensabfragen von Datapavan nutzen denselben Proxy auf ihre eigene Weise: zuerst direkt und nur dann durch ihn, über
die Adresse des Servers, wenn sie sich nicht direkt verbinden können.

Wenn Sie eine WireGuard-Konfiguration Ihres VPN-Anbieters hinzufügen, verbindet sich Datapavan Advanced für die Apps,
die Sie durch sie senden, mit dem Server dieses Anbieters, dem, den die Konfiguration nennt; ihre Namensabfragen gehen
durch sie an den DNS-Server der Konfiguration. Solange irgendeine App durch eine Konfiguration geht, gehen auch der
Ping jeder App und Datenverkehr, für den Android keine App nennt, durch Ihre Standardkonfiguration, worauf Datapavan
hinweist, und warten, solange sie sich nicht öffnen lässt. Das gilt auch für Ihr lokales Netzwerk. Nur was über UDP
dorthin gesendet wird, geht direkt, solange Sie die Apps dieser Konfiguration direkt darauf zugreifen lassen; unter
Android 17 geht es nirgendwohin. Android 10 sagt nicht, zu welcher App eine Namensabfrage gehört, daher gehen dort die
Namensabfragen aller Apps an den DNS-Server Ihrer Standardkonfiguration (es sei denn, „Only Oblivious DoH“ ist an), und dieser sieht die Namen, auch die Namen, die von Apps abgefragt werden, die Sie durch Ihr Tool zum Umgehen von
Netzsperren senden. Solange dieser Server nicht antwortet, gehen die Namensabfragen auf den verschlüsselten Wegen von
Datapavan. Wo die Konfiguration ihren Server über einen Hostnamen nennt, schlägt Datapavan ihn auf denselben
verschlüsselten Wegen nach; nur wenn keiner antwortet und „Strikter Modus“ und „Only Oblivious DoH“ aus sind, tut das
der Resolver Ihres Netzwerks, der dann sehen kann, welchen Anbieter Sie nutzen, und Datapavan sagt das. Datapavan liest
einen QR-Code ohne die Kamera-Berechtigung: Die eigene Kamera-App des Telefons nimmt das Foto dafür auf, oder Sie wählen
ein Bild.

## Berechtigungen und wofür sie nötig sind

| Berechtigung | Wofür | Ab |
|---|---|---|
| Installierte Apps sehen | Apps und ihre Berechtigungen auflisten | v0.1 |
| Zugriff auf Nutzungsdaten (von Ihnen in den Einstellungen erteilt; optional) | Zeigen, wie viele Daten jede App gesendet und empfangen hat und welche Apps Sie lange nicht geöffnet haben. Dafür liest Datapavan nur Summen und das Datum, an dem jede App zuletzt genutzt wurde, und behält nichts davon; Datapavan Basic liest nie, welche App Sie wann geöffnet haben. Wenn Sie eine einzelne Aktivität in einer App prüfen, liest es außerdem die Gesamtzähler des Datenverkehrs des Telefons, für die keine Berechtigung nötig ist, um zu sehen, ob die Zählung von Android aktuell ist; diese Zahlen bleiben im Arbeitsspeicher, solange die Prüfung auf dem Bildschirm ist | v0.1 |
| Zugriff auf Nutzungsdaten, in Datapavan Advanced | Für jede Verbindung erkennen, ob Sie ihre App in dem Moment benutzt haben, sie mit einer Benachrichtigung lief, die Android anzeigte (Musik, Navigation), oder keines von beiden. Dafür liest Advanced außerdem die Aufzeichnung von Android ab dem Start des Telefons darüber, welche App wann auf dem Bildschirm war, welche Apps einen Vordergrunddienst ausführten, welche Sie auf andere Weise benutzt haben (etwa durch Tippen auf ihre Benachrichtigung) und wann sich der Bildschirm ein- oder ausschaltete und der Sperrbildschirm erschien; und ob jede App Benachrichtigungen anzeigen darf. Was es dabei erfährt, behält es im Arbeitsspeicher für die Ansicht „Now“ und, wenn Sie ein Verbindungsprotokoll führen, als Zustand jedes Eintrags, für die von Ihnen gewählten Tage; und ab 0.3.0, nur wenn Sie sie einschalten, in den Summen des Basiswerts und in den Tagen mit einer Markierung. Ab 0.3.0 dient dieser Zugriff auch dem Sensorprotokoll, das im Arbeitsspeicher und in diesem Verbindungsprotokoll behält, welche Apps das Mikrofon oder eine Kamera genutzt haben könnten; und damit liest Advanced, wie viel jede App nach Androids eigener Zählung gesendet und empfangen hat, für das, was „Now“ über Datenverkehr außerhalb des VPN sagt, nur im Arbeitsspeicher | Datapavan Advanced, ab 0.2.0 |
| Netzwerkstatus | Erkennen, ob ein VPN aktiv ist. Diese Berechtigung erlaubt keine Verbindung | v0.1 |
| Überlagerungen anderer Apps ausblenden | Ab Android 12: Solange Datapavan auf dem Bildschirm ist, können andere Apps nichts darüber anzeigen. Diese Berechtigung erlaubt keine Verbindung | Datapavan Basic ab der Version nach 0.1.2 und Datapavan Advanced |
| Screenshots und Bildschirmaufzeichnungen erkennen | Ab Android 14 meldet Android Datapavan, wenn ein Screenshot seines Bildschirms aufgenommen wird, und ab Android 15, wenn sein Bildschirm aufgezeichnet wird, damit Datapavan darauf hinweisen kann. Datapavan bekommt nie das Bild oder die Aufzeichnung und behält nur eine Zahl im Arbeitsspeicher, solange es läuft. Die Screenshot-Vorschau von Android sagt dann, dass Datapavan den Screenshot erkannt hat. Diese Berechtigung erlaubt keine Verbindung | Beide Editionen, ab 0.2.0 |
| VPN (von Ihnen erteilt) | Die **lokale** Firewall. Der Datenverkehr wird auf dem Telefon gefiltert und nie an uns gesendet | Datapavan Advanced, ab 0.2.0 |
| Internet | Den Datenverkehr anderer Apps durch die lokale Firewall weiterleiten. Datapavan Basic fragt nie danach | Datapavan Advanced, ab 0.2.0 |
| Benachrichtigungen (von Ihnen erteilt, ab Android 13) | Zwei Hinweise zu den WireGuard-Konfigurationen: wenn eine, die unter „Nichts auf diesem Telefon behalten“ gespeichert ist, darauf wartet, dass Sie das Telefon entsperren, und wenn Datapavan nicht mehr öffnen kann, was es gespeichert hat, und Ihre Apps zurückhält, bis Sie wählen. Einer, wenn Datapavan seine eigenen Einstellungen nicht mehr öffnen kann, etwa nachdem der Schlüsselspeicher des Telefons zurückgesetzt wurde, und Ihre Apps zurückhält, bis Sie wählen. Ab 0.2.2: einer, wenn das VPN von Datapavan gestoppt ist, ohne dass Sie es ausgeschaltet haben; einer, wenn Android Datapavan vom Netzwerk abgeschnitten hat, bis das Telefon neu startet; und unter Android 10 einer, wenn das Telefon einen Neustart braucht, bevor Datapavan aufhört, Android zu fragen, zu welcher App eine Verbindung gehört, und einer, wenn es damit aufgehört hat. Wenn Sie ihn einschalten, einer, solange die Namen, nach denen Apps fragen, die direkt gehen, an den Resolver Ihres Netzwerks gehen, weil kein verschlüsselter Weg antwortet. Ab 0.3.0, mit „Only Oblivious DoH“: einer, solange Namen keine Antwort bekommen, wenn Sie ihn eingeschaltet lassen, und einer, solange Sie diesen Schalter pausiert haben, der sagt, bis wann. Wenn Sie die Zusammenfassung wählen, und nur ohne „Nichts auf diesem Telefon behalten“: wie viele Apps, die Sie nicht benutzt haben, in den letzten 10 Minuten Daten gesendet haben, und wie viel, oder wie viel ohne App-Namen gesendet wurde (ab 0.3.0, wenn Sie auch das einschalten, außerdem, wie lange das Mikrofon und die Kameras bei ausgeschaltetem Bildschirm höchstens in Gebrauch waren, ohne eine App zu nennen und ohne etwas über Ihre Telefonanrufe), auf dem Sperrbildschirm ausgeblendet und nicht an eine gekoppelte Wear-OS-Uhr gesendet. Ab 0.3.0, wenn Sie ihn einschalten, und nur ohne „Nichts auf diesem Telefon behalten“, ein Hinweis, wie viele Nutzungen des Mikrofons und der Kameras bei ausgeschaltetem Bildschirm es zum Ansehen gibt, und, wenn Sie auch das einschalten, wie viele Apps eine Markierung haben, in derselben Zahl, ebenso ausgeblendet und nicht an eine Uhr gesendet. Keiner davon nennt eine App, einen Anbieter oder eine Konfiguration | Datapavan Advanced, ab 0.2.0 |
| Lokales Netzwerk (von Ihnen erteilt, ab Android 17, das diese Berechtigung unter „Geräte in der Nähe“ aufführt) | Ab Android 17 prüft Android den Datenverkehr, den Apps an Ihr lokales Netzwerk senden (einen Drucker, einen Fernseher, die Seite des Routers), als Datenverkehr von Datapavan Advanced, weil er das Telefon über das VPN von Datapavan verlässt. Mit dieser Berechtigung leitet Datapavan diesen Datenverkehr für die Apps weiter, die die Berechtigung selbst haben, und verweigert ihn den anderen, wie Android es tun würde. Datapavan fragt bei der Einrichtung und in „Now“ danach | Datapavan Advanced, ab 0.2.0 |
| Androids Aufzeichnung der App-Vorgänge (`GET_APP_OPS_STATS`; von Ihnen per USB erteilt, von einem Computer aus, nie in der App) | Die letzte Nutzung von Mikrofon und Kameras durch jede App lesen, und wann Android zuletzt aufgezeichnet hat, dass sie die Zwischenablage gelesen hat (unter Android 10: danach gefragt hat) oder benachrichtigt wurde, dass sich die Zwischenablage geändert hat (nie, was darin stand), aus Androids eigener Aufzeichnung, jeweils eine Art der Nutzung. Wer diese Berechtigung hält, könnte die letzte Nutzung jeder Art von Zugriff durch jede App lesen, etwa Standort, Kontakte, SMS oder Anrufliste, und unter Android 11 bis 16 könnte eine dafür gebaute App auch Androids Verlauf dieser Nutzung lesen; Datapavan ist nicht dafür gebaut, diesen Verlauf zu lesen, und liest nur die letzte Nutzung des Mikrofons, der Kameras und der Zwischenablage. Sie bewirkt nichts, bis Sie sie erteilen und in der App zustimmen, und Sie können sie mit einem Computer, wie die Anleitung der App zeigt, oder durch Deinstallieren zurücknehmen | Beide Editionen ab 0.3.0, von GitHub, F-Droid und Obtainium; nicht Datapavan Basic aus Google Play |
| Netzwerkstatus ändern | Nur unter Android 10 und 11: dem Netzwerk unter dem VPN (WLAN oder mobile Daten) folgen, wenn es wechselt, weil die eigenen Verbindungen von Datapavan in seinem eigenen VPN laufen. Ab Android 12 wird diese Berechtigung nicht angefordert | Datapavan Advanced, ab 0.2.0 |

## Optionale Aktualisierungen der Tracker-Listen (geplant)

Datapavan selbst importiert nur signierte Listendateien. Falls optionale Downloads kommen, werden sie
von einem öffentlichen Spiegelserver geladen, und nur, wenn Sie das einschalten. Wie bei jedem Download:

- sieht der Betreiber des Spiegelservers Ihre IP-Adresse und den Zeitpunkt der Anfrage;
- können der Betreiber und jeder, der Ihr Netzwerk beobachtet, erkennen, dass das Gerät Datapavan nutzt.

Die Anfrage enthält nichts über Ihr Telefon, Ihre Apps oder Ihre Aktivität. Aktualisierungen sind signiert, und ältere
Listen werden nie anstelle neuerer akzeptiert. Sie können Aktualisierungen ausschalten und Listendateien
manuell importieren. Sobald es Spiegelserver gibt, werden diese Hinweise jeden Betreiber nennen und angeben, was er
protokolliert und wie lange.

## Kontakt

Fragen zu diesen Hinweisen: Eröffnen Sie ein Issue auf GitHub. Für alles Vertrauliche nutzen Sie das private
Meldeformular, das in [SECURITY.md](https://github.com/visadahyu/datapavan/blob/main/SECURITY.md) genannt wird.

**Wenn Sie an das Projekt schreiben,** hat es Ihre E-Mail-Adresse und das, was Sie geschrieben haben. Die E-Mail
liegt auf dem eigenen Server des Projekts und auf dem Computer des Maintainers. Der Maintainer liest sie und nutzt
dabei möglicherweise einen KI-Dienst als Hilfe. Sie wird gelöscht, sobald die Sache abgeschlossen ist, spätestens
nach einem Jahr, oder sobald Sie darum bitten. Wenn das Projekt etwas davon öffentlich macht, dann den gemeldeten
Fehler und nie, wer ihn gemeldet hat.
