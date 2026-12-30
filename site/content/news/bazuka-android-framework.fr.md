---
title: "ThreatFabric décrit Bazuka, un logiciel malveillant Android qui se cache derrière une image de l’écran d’accueil"
date: 2026-11-18
categories: ["malware"]
params:
  head: "Bazuka : un malware Android derrière un faux écran d’accueil"
  source: "ThreatFabric"
  link: "https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html"
  what: "ThreatFabric a trouvé Bazuka fin octobre en enquêtant sur une appli de relais de cartes bancaires : un dropper, un noyau et 23 modules qui enregistrent les frappes au clavier, capturent le code PIN ou le schéma de verrouillage, lisent les SMS et les codes à usage unique, remplacent les adresses de portefeuilles de cryptomonnaies dans le presse-papiers et relaient les données de cartes sans contact. Grâce au service d’accessibilité, il désactive le composant de protection de Google Play et active « Débogage sans fil » pour s’octroyer davantage d’accès. Il peut masquer ce qu’il fait derrière une capture de l’écran d’accueil ou de verrouillage."
  why: "La victime installe d’abord une appli depuis une page de téléchargement, attirée par exemple par des contenus pour adultes ; une fois le service d’accessibilité obtenu, le logiciel malveillant s’accorde lui-même ses autorisations."
  disputed: "ThreatFabric ne nomme ni banque ni pays visés et ne donne aucun nombre de victimes. Des réglages de son générateur de droppers visent à aider l’appli à passer l’examen de Google Play, ce que ThreatFabric lit comme l’intention de ses auteurs d’utiliser Google Play, mais il n’a vu aucun signe que cela se soit produit."
---

## Contexte

ThreatFabric, une entreprise néerlandaise de sécurité mobile, étudie les chevaux de Troie bancaires : des logiciels malveillants qui volent de l’argent ou l’accès à des comptes depuis les téléphones. Un type en plein essor, le logiciel malveillant de relais NFC, lit la carte bancaire sans contact de la victime par le téléphone et relaie ses données à des criminels situés ailleurs. ThreatFabric explique que ce type de logiciel malveillant a généralement une conception simple : une appli de lecture, une appli qui émule la carte et un serveur entre les deux.

## Ce qui s’est passé

Le 18 novembre 2026, ThreatFabric a publié son analyse de Bazuka, qu’il a trouvé fin octobre 2026 en enquêtant sur un incident impliquant une appli de relais NFC. Ce qu’il pensait être une simple enveloppe autour d’un projet open source s’est révélé être un framework complet de logiciel malveillant : un dropper ou téléchargeur, un noyau et 23 modules.

Dans l’échantillon que ThreatFabric a pu retracer, le nom de fichier du dropper indiquait un contenu pour adultes comme appât, un thème devenu courant selon lui. Le dropper demande à la victime l’autorisation d’installer des applis provenant d’autres sources, puis installe l’étape suivante, qui charge le noyau et les modules dont les opérateurs ont besoin. Les criminels qui attirent les victimes, appelés traffers, créent des pages d’atterrissage avec un prétexte comme des applis IPTV.

Le noyau transmet des informations sur l’appareil au serveur des opérateurs et attend des commandes. Il s’accorde des autorisations par le service d’accessibilité et par ADB, le canal de débogage d’Android : il peut ouvrir les Paramètres, activer « Options pour les développeurs » et « Débogage sans fil », et capturer le code d’association pour se connecter lui-même au service de débogage. Il utilise le service d’accessibilité pour désactiver le composant de protection de Google Play. Il peut, sur commande, afficher une capture de l’écran d’accueil ou de l’écran de verrouillage par-dessus tout le reste, une technique de superposition que ThreatFabric dit n’avoir jamais vue auparavant, et il peut résister à la désinstallation et effacer ses propres données.

Les modules comprennent un enregistreur de frappe qui recherche des numéros de carte, des adresses de portefeuille et des mots de passe ; la capture du code PIN, du mot de passe ou du schéma de l’écran de verrouillage ; la lecture, l’envoi et la suppression de SMS et la récupération de codes à usage unique ; le remplacement d’adresses de portefeuille BTC, ETH, TRC20 et SOL dans le presse-papiers ; la lecture des contacts ; la localisation ; les photos, la vidéo de la caméra et le son du micro ; le contrôle à distance et la diffusion de l’écran ; le renvoi d’appels et les requêtes USSD ; un proxy qui fait passer le trafic d’autres personnes par le téléphone ; et la lecture de cartes bancaires sans contact. Le panneau de contrôle des opérateurs, dont le code était exposé sans connexion, intègre des modèles de langage d’IA qui aident les opérateurs à noter les victimes et à gérer les infections.

## Qui est concerné

Le rapport concerne les téléphones Android. ThreatFabric ne dit pas quelles banques, quels pays ni combien de personnes ont été visés. Il note que le noyau recherche des éléments d’écran en russe, en anglais, en chinois et en japonais, et qu’il observe déjà les premières tentatives d’utilisation du framework en conditions réelles.

## Ce que l’on peut faire

Aucune des deux sources ne donne de conseils aux utilisateurs. Le rapport montre que l’infection retracée a commencé par une appli téléchargée sur un site web, en dehors de Google Play, qui demandait l’autorisation d’installer d’autres applis ; que le logiciel malveillant a ensuite cherché à obtenir le service d’accessibilité ; et qu’il active lui-même « Options pour les développeurs » et « Débogage sans fil ».

## Ce qui est contesté ou inconnu

ThreatFabric n’a pas pu obtenir l’étape qu’installe le dropper. Il a trouvé dans le panneau de contrôle des réglages permettant de créer un dropper avec un minimum d’autorisations, afin que l’appli passe plus facilement l’examen de Google Play ; il y voit l’intention des auteurs de distribuer par Google Play, mais dit n’avoir vu aucun signe que cela se soit produit. Il ne nomme ni victimes, ni banques, ni pays, et ne donne aucun nombre d’infections.

## Sources

- ThreatFabric, [Bazuka: The Fraud Framework That Can Do It All](https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all), 18 novembre 2026.
- The Hacker News, [Bazuka Android Malware Uses Fake Screen Overlays to Hide Credential Theft and Device Control](https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html), 20 novembre 2026.
