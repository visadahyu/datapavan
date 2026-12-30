---
title: "UltraMob, logiciel espion déguisé en assistance téléphonique, est resté six mois sur l’App Store d’Apple"
date: 2026-11-30
categories: ["spyware", "malware"]
params:
  head: "UltraMob : un logiciel espion resté six mois sur l’App Store"
  source: "Osservatorio Nessuno"
  link: "https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html"
  what: "MySupport, une appli pour iPhone présente environ six mois sur l’App Store d’Apple en 2026, était un logiciel espion commercial, a rapporté le 30 novembre le groupe italien de défense des droits numériques Osservatorio Nessuno. Le groupe a nommé ce logiciel espion UltraMob et l’attribue à la société italienne Robco SpA. Une fois activée par un code, l’appli pour iPhone pouvait enregistrer le son, suivre la position du téléphone et copier les contacts et les photos. Une version Android, capable de davantage, était proposée sur des copies des pages d’assistance d’opérateurs téléphoniques en Italie. Des pages imitant un hôpital et une loterie poussaient aussi à installer le logiciel espion."
  why: "Aucune des deux versions n’arrivait seule sur un téléphone : il fallait qu’une personne l’installe et lui accorde les accès demandés. Le signal d’alerte est donc la demande elle-même. Méfiez-vous d’une page d’assistance ou d’un appel qui vous demande d’installer une appli hors de la boutique, de désactiver Play Protect, d’activer l’accès d’accessibilité, d’exécuter un raccourci ou de saisir un code. L’appli pour iPhone montre aussi qu’une place dans la boutique officielle ne prouve pas qu’une appli est sûre."
  disputed: "L’attribution à Robco est celle des chercheurs eux-mêmes, tirée de serveurs partagés, de noms concordants et de registres d’entreprises. Security Affairs rapporte que Robco et une société liée, Makrovision, n’ont pas répondu à des messages ; aucune réponse de l’une ou de l’autre n’a été trouvée dans les sources. Apple a dit avoir retiré l’appli parce qu’un code caché recueillait des données des utilisateurs, en violation de ses règles. Security Affairs rapporte aussi que les chercheurs n’ont trouvé aucune victime infectée, et les sources ne disent pas qui a utilisé le logiciel espion."
---

## Contexte

Osservatorio Nessuno, une association à but non lucratif animée par des bénévoles, qualifie UltraMob de logiciel espion à bas coût. Un tel logiciel espion n’entre pas par des failles que personne ne connaît encore. Il repose sur une histoire qui amène les gens à l’installer et à approuver ses accès. En avril 2026, le groupe avait décrit un autre exemple venu d’Italie, Morpheus, rattaché à une autre société.

## Ce qui s’est passé

Le groupe a commencé ses recherches en février 2026. Apple a été contactée pour la première fois le 1er octobre, par l’intermédiaire d’un partenaire, et selon la chronologie du groupe, elle a retiré MySupport le 7 octobre. Le rapport a été publié le 30 novembre 2026.

**Sur l’iPhone,** MySupport se présentait comme un outil de vérification de la couverture réseau. Un test audio demandait à la personne de répéter des chiffres, ce qui donnait le micro à l’appli. Des fonctions de suppression des contacts et des images en double lui donnaient les contacts et la photothèque. L’espionnage ne commençait qu’une fois que la personne avait exécuté un raccourci (une automatisation pour l’app Raccourcis d’Apple) et saisi un code pour une version « Pro ». Les chercheurs pensent que le code n’allait qu’à des personnes choisies, peut-être par appel ou par SMS. La dernière version, du 30 septembre, pouvait aussi lire les discussions WhatsApp grâce à une faille déjà publique. Cela marchait sur iOS 26.0 à 26.6.1 et sur une bêta d’iOS 27.0 ; Apple a depuis corrigé la faille.

**Sur Android,** les pages d’assistance copiées proposaient une appli appelée Smart Scan. Dans un cas au moins, rapporte The Hacker News, les instructions disaient de désactiver Google Play Protect, d’autoriser les applis de sources inconnues et d’accorder l’accès d’accessibilité. Avec cet accès, l’appli se donnait d’autres autorisations derrière un faux écran d’attente. Elle pouvait alors :

- enregistrer le son et l’écran, et prendre des photos ;
- lire les discussions WhatsApp, Telegram et Facebook Messenger quand elles étaient ouvertes ;
- recueillir l’historique de navigation et les notifications Gmail ;
- masquer son icône, prendre le nom « Impostazioni » (« Paramètres » en italien) et bloquer les tentatives de la supprimer.

## Qui est concerné

Les pages imitaient les opérateurs Very Mobile, TIM, Vodafone, WindTre, Lyca Mobile et Kena Mobile, la page des dossiers médicaux de l’hôpital Istituto Ortopedico Rizzoli et le jeu Lotto. Le rapport décrit ces noms comme imités, non comme impliqués. Les pages n’étaient qu’en italien, mais le logiciel espion prend aussi en charge les téléphones réglés dans d’autres langues, dont l’anglais, le français et l’arabe.

Sensor Tower, qui estime les téléchargements, situe MySupport en dessous de 5 000. Cela ne montre pas combien de personnes ont activé le logiciel espion.

## Ce que l’on peut faire

Le rapport recommande ces vérifications à toute personne qui a pu être visée :

- Se souvenir : après un message, un appel ou une panne de service, quelqu’un a-t-il demandé d’installer un logiciel, d’ouvrir un lien, d’exécuter un raccourci ou de saisir un code d’activation ?
- Dans WhatsApp, Signal et Telegram, regarder la liste des appareils liés ou des sessions actives. Mettre fin à ceux que l’on ne reconnaît pas, et changer le code PIN ou le mot de passe de l’appli.
- Dans son compte Google, déconnecter les appareils que l’on ne reconnaît pas et activer la validation en deux étapes.
- Sur Android, ouvrir les Paramètres, puis « Accessibilité », et voir quelles applis téléchargées y sont activées.
- Sur un iPhone, chercher dans l’app Raccourcis les raccourcis que l’on n’a pas créés. Dans Réglages, « Confidentialité et sécurité », voir quelles applis peuvent utiliser le micro, les contacts, les photos et la position.
- Regarder dans l’utilisation de la batterie si des applis inconnues, ou qui ont l’air de faire partie du système, figurent en haut de la liste.

Si quelque chose semble anormal, contacter Osservatorio Nessuno ou une organisation d’aide de confiance et, si possible, ne pas supprimer l’appli avant : cela aide l’analyse.

## Ce qui est contesté ou inconnu

Les chercheurs pensent que MKV Srls, l’éditeur affiché dans la boutique, était une société aujourd’hui dissoute, utilisée pour ne pas exposer le nom des sociétés principales. Une autre société du même nom est en activité ; ce n’est pas celle que visent les chercheurs. Ils n’ont pu examiner qu’un seul échantillon Android, celui aux couleurs de Very Mobile, et sont convaincus que les autres pages utilisaient le même logiciel espion. Les sources divergent sur les dates : The Hacker News, citant Sensor Tower, dit que MySupport a été publiée le 31 mars 2026, alors que la plus ancienne version de la liste des chercheurs est du 2 avril ; Security Affairs note que 404 Media date le retrait de l’App Store de la fin septembre, et non du 7 octobre.

## Sources

- Osservatorio Nessuno, [UltraMob: Android and iOS Spyware framework](https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/), 30 novembre 2026.
- The Hacker News, [Commercial iPhone Spyware UltraMob Went Undetected on Apple's App Store for Six Months](https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html), 5 décembre 2026.
- Security Affairs, [UltraMob: Italian Spyware That Got Onto Apple's App Store](https://securityaffairs.com/204381/malware/ultramob-italian-spyware-that-got-onto-apples-app-store.html), 1er décembre 2026.
