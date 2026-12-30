---
title: "iOS 27.3.1 corrige une faille de la sauvegarde peut-être utilisée dans des attaques ciblées contre des iPhone"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "iOS 27.3.1 corrige une faille iPhone peut-être exploitée"
  source: "Apple"
  link: "https://support.apple.com/en-us/150281"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html"
  what: "Le 21 décembre, Apple a publié iOS 27.3.1 et iPadOS 27.3.1, qui corrigent une faille du composant de sauvegarde des iPhone et des iPad qui, selon Apple, a peut-être déjà servi à attaquer des personnes précises. Un fichier de base de données piégé pouvait amener l’appareil à exécuter le code d’un attaquant (CVE-2026-145459). La même mise à jour corrige un défaut dans la vérification des certificats, qui pouvait permettre à quelqu’un contrôlant le réseau d’intercepter le trafic (CVE-2026-114015), et une fuite qui pouvait montrer aux sites web l’adresse IP d’une personne malgré le relais privé activé (CVE-2026-145443)."
  why: "La vérification du certificat est le moyen par lequel un téléphone s’assure qu’il parle au vrai site ou au vrai service ; la faille pouvait donc permettre à quelqu’un maîtrisant le réseau de se placer entre les deux. Apple l’a corrigée aussi pour des appareils plus anciens, dans iOS et iPadOS 18.7.13, iPadOS 26.7.5 et iPadOS 17.7.12. Les pages de ces versions ne mentionnent que ce correctif, pas les deux autres."
  disputed: "Apple ne dit pas qui a été attaqué, par qui ni combien de fois. The Hacker News déduit du rôle de Citizen Lab dans le signalement de la faille de sauvegarde qu’un logiciel espion mercenaire pourrait être en cause ; Apple ne le dit pas. Que la faille des certificats soit présente dans les appareils depuis 2018 est l’estimation d’un seul chercheur extérieur. Tommy Mysk, l’un des deux chercheurs crédités pour la fuite du relais privé, dit que la 27.3.1 la corrige, mais que les réglages DNS du téléphone peuvent encore fuiter."
---

## Contexte

Une faille zero-day est une faille que des attaquants ont utilisée avant qu’un correctif existe. Apple parle peu de ces cas : par principe, l’entreprise n’évoque pas un problème de sécurité avant d’avoir enquêté et de disposer d’un correctif.

TLS est le chiffrement qui protège en chemin le trafic du web et des applis. Il ne fonctionne que si le téléphone vérifie le certificat, la preuve que l’interlocuteur est bien celui qu’il prétend être.

Le relais privé fait partie de l’abonnement payant iCloud+. Il fait passer le trafic de Safari par deux relais, pour que les sites web ne voient pas l’adresse IP de la personne.

## Ce qui s’est passé

Le 21 décembre 2026, Apple a publié trois correctifs dans iOS 27.3.1 et iPadOS 27.3.1 :

- **La faille de sauvegarde** (CVE-2026-145459), dans un composant appelé MobileBackup. Le traitement d’une base de données SQLite piégée, un format de fichier courant pour les données d’applis, pouvait exécuter le code d’un attaquant. Apple dit avoir connaissance d’un rapport selon lequel la faille aurait été utilisée dans « une attaque extrêmement sophistiquée contre des personnes précisément ciblées » sur des versions antérieures à iOS 27.3. Elle crédite Maddie Stone, d’OpenAI, et Bill Marczak, de Citizen Lab.
- **La faille des certificats** (CVE-2026-114015), dans le composant boringssl. Apple dit qu’un attaquant en position privilégiée sur le réseau peut être en mesure d’intercepter le trafic. Alex Radocea, fondateur de Supernetworks, a étudié le correctif : quand le premier certificat, celui qui identifie le site, ne pouvait pas être lu, le code continuait et l’acceptait quand même.
- **La fuite du relais privé** (CVE-2026-145443), dans WebKit, le moteur de Safari. Un site web pouvait apprendre l’adresse IP d’une personne alors que le relais privé était activé. Les chercheurs Talal Haj Bakry et Tommy Mysk avaient signalé la même fuite, qu’Apple avait corrigée dans iOS 26.6.1 ; The Hacker News a écrit le 15 décembre qu’elle était revenue avec iOS 27.3.

Le 22 décembre, l’agence américaine de cybersécurité CISA a ajouté la faille de sauvegarde à sa liste des failles dont l’exploitation est connue. The Hacker News dit que les agences civiles fédérales américaines ont jusqu’au 25 décembre pour installer le correctif.

## Qui est concerné

- Les trois correctifs, dans la 27.3.1 : iPhone 11 et modèles ultérieurs ; iPad Pro 12,9 pouces à partir de la 4e génération, iPad Pro 11 pouces à partir de la 2e, iPad Air à partir de la 4e, iPad à partir de la 9e et iPad mini à partir de la 6e.
- Le correctif des certificats seulement, dans iOS et iPadOS 18.7.13 : iPhone XS, XS Max et XR, et iPad 7e génération.
- Le correctif des certificats seulement, dans iPadOS 26.7.5 : iPad Pro 12,9 pouces 3e génération, iPad Pro 11 pouces 1re génération, iPad Air 3e génération, iPad 8e génération et iPad mini 5e génération.
- Le correctif des certificats seulement, dans iPadOS 17.7.12 : iPad Pro 12,9 pouces 2e génération, iPad Pro 10,5 pouces et iPad 6e génération.

The Hacker News recense des correctifs de la faille des certificats dans les systèmes d’Apple pour Mac, montre, téléviseur et autres appareils également.

## Ce que l’on peut faire

Installer la mise à jour proposée pour l’appareil : la 27.3.1, ou la version ci-dessus qui correspond à un modèle plus ancien. BleepingComputer conseille de le faire dès que possible, même si les attaques connues visaient peu de personnes. La liste d’Apple des mises à jour de ce jour-là ne comporte aucune version d’iOS 26 pour les iPhone, seulement une pour les iPad.

## Ce qui est contesté ou inconnu

Apple ne donne aucun détail sur l’attaque ni sur ses cibles. Qu’il s’agisse d’un logiciel espion mercenaire visant des membres de la société civile est une déduction de The Hacker News, pas une affirmation d’Apple. Les pages d’Apple sur les anciennes versions ne disent pas si la faille de sauvegarde ou la fuite du relais privé y existe.

Radocea compare la faille des certificats à « goto fail », une faille grave d’Apple de 2014, et estime qu’elle est présente dans les appareils depuis 2018. Apple ne donne pas de telle date et ne dit pas que cette faille a été exploitée. Mysk a dit à The Hacker News que les requêtes qui résolvent à l’avance les noms de sites révèlent encore les réglages DNS de l’iPhone après la mise à jour.

## Sources

- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21 décembre 2026.
- The Hacker News, [Apple Patches iPhone Zero-Day Vulnerability Suspected of Exploitation in Targeted Attacks](https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html), 22 décembre 2026.
- Apple, [About the security content of iPadOS 26.7.5](https://support.apple.com/en-us/150282), 21 décembre 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21 décembre 2026.
- Apple, [About the security content of iPadOS 17.7.12](https://support.apple.com/en-us/150284), 21 décembre 2026.
- Apple, [Apple security releases](https://support.apple.com/en-us/100100), consulté le 23 décembre 2026.
- BleepingComputer, [Apple patches MobileBackup zero-day flaw exploited in attacks](https://www.bleepingcomputer.com/news/security/apple-patches-mobilebackup-zero-day-flaw-exploited-in-attacks/), 22 décembre 2026.
- Supernetworks, [Apple TLS is bugged, yet again](https://www.supernetworks.org/pages/blog/never-a-boring-ssl), par Alex Radocea, 21 décembre 2026.
- The Hacker News, [Apple iOS 27.3 Brings Back iCloud Private Relay Bug Exposing Real IP Addresses](https://thehackernews.com/2026/12/apple-ios-273-brings-back-icloud.html), 15 décembre 2026.
- CISA, [CISA Adds Two Known Exploited Vulnerabilities to Catalog](https://www.cisa.gov/news-events/alerts/2026/12/22/cisa-adds-two-known-exploited-vulnerabilities-catalog), 22 décembre 2026.
