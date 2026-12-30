---
title: "iPhone : une faille AirDrop pouvait ouvrir des fichiers sans un geste"
date: 2026-12-24
categories: ["flaws"]
params:
  head: "Une faille AirDrop pouvait ouvrir des fichiers sans un geste"
  source: "Calif"
  link: "https://calif.io/research/airdrop"
  source2: "Apple"
  link2: "https://support.apple.com/en-us/150281"
  what: "Une faille qu’Apple a corrigée le 21 décembre pouvait permettre à quelqu’un se trouvant à proximité de se faire passer, via AirDrop, pour le propriétaire d’un iPhone, si bien que le téléphone acceptait un fichier et l’ouvrait sans aucun geste, a rapporté la société de sécurité Calif le 24 décembre. Dans son test, cela fonctionnait même quand AirDrop était réglé pour ne recevoir que des contacts. Calif dit avoir ensuite pris le contrôle du téléphone de test avec trois autres exploits de son cru, qu’elle n’a pas publiés. Le correctif se trouve dans iOS 27.3.1, et dans iOS 18.7.13 pour les iPhone XS, XS Max et XR. La note d’Apple ne décrit la faille (CVE-2026-114015) que comme un risque d’interception du trafic réseau."
  why: "Un fichier nuisible a d’habitude besoin que quelqu’un l’ouvre. Ici, dit Calif, le téléphone le faisait de lui-même, et le réglage qui limite la réception aux contacts (Contacts Only) ne l’empêchait pas. La mise à jour ferme cette faille, mais pas tout ce que Calif décrit : quelqu’un qui a déjà pénétré dans un appareil d’un compte Apple peut copier sa clé AirDrop et envoyer des fichiers aux autres appareils du compte, même s’ils sont à jour."
  disputed: "Que la faille touche AirDrop est une constatation de Calif, montrée sur ses propres téléphones. The Hacker News n’a trouvé aucune reproduction indépendante, aucune réponse publique d’Apple aux constatations sur AirDrop et aucun signalement d’attaques utilisant cette méthode. La prise de contrôle du téléphone entier repose sur le récit et la vidéo de Calif : les journaux qu’elle a publiés s’arrêtent au moment où le fichier s’ouvre."
---

## Contexte

AirDrop envoie des fichiers entre des appareils Apple proches l’un de l’autre. Un fichier venant d’une autre personne attend que le destinataire touche « Accepter ». Les fichiers échangés entre des appareils connectés au même compte Apple sont acceptés automatiquement, indique le guide d’Apple. Calif ajoute qu’un tel fichier est aussi ouvert, dans l’appli qui gère son type.

Pour savoir qui envoie, les deux appareils se montrent des certificats, une sorte de carte d’identité numérique. La faille se trouvait dans la manière dont le logiciel d’Apple les vérifiait.

## Ce qui s’est passé

**La faille des certificats.** Le 21 décembre, Apple a publié iOS 27.3.1 et a écrit qu’un attaquant en position privilégiée sur le réseau peut être en mesure d’intercepter le trafic. Calif a étudié le correctif et constaté que le même défaut touchait AirDrop : un ordinateur portable pouvait passer pour le propriétaire du téléphone sans avoir aucune de ses clés. Dans sa vidéo, un iPhone 18 Pro sous iOS 27.3 accepte et ouvre un PDF que personne n’a touché. Un iPhone 15 Pro sous iOS 27.2.1 a fait de même. Un téléphone sous 27.3.1 a refusé l’identité falsifiée.

**Une clé volée.** La seconde voie n’a pas besoin de la faille, et la mise à jour ne la ferme pas. Quelqu’un qui contrôle déjà un appareil peut copier la clé que celui-ci utilise pour AirDrop, puis apparaître comme un véritable appareil du même compte. Dans le test de Calif, un téléphone sous iOS 27.3.1 a accepté et ouvert un PDF envoyé de cette façon.

**Un bug distinct.** Calif mentionne aussi un autre bug, sans rapport avec la vérification des certificats, qu’un inconnu de passage pourrait utiliser et qui fonctionne encore sous iOS 27.3.1. Elle dit être en train de le signaler à Apple et ne donne pas de détails avant qu’il soit corrigé.

## Qui est concerné

Selon Calif, les iPhone sous iOS 27.3 et versions antérieures où AirDrop est activé. Elle a montré la faille sur deux iPhone, sous 27.3 et 27.2.1. L’attaquant doit être à proximité et a besoin de deux éléments du compte Apple du propriétaire. Calif dit qu’ils ne sont pas secrets : un iPhone les montre aux personnes enregistrées dans ses contacts.

Apple propose iOS 27.3.1 pour l’iPhone 11 et les modèles ultérieurs, et iOS 18.7.13 pour les iPhone XS, XS Max et XR. The Hacker News recense le correctif des certificats pour les iPad, les Mac et d’autres appareils Apple également, mais les tests d’AirDrop ne portaient que sur des iPhone.

Les responsables de BoringSSL, la bibliothèque open source sur laquelle repose le composant d’Apple, disent que seule l’intégration faite par Apple est touchée et que les autres utilisateurs de la bibliothèque n’ont rien à faire.

## Ce que l’on peut faire

- Installer la mise à jour sur chaque appareil connecté au même compte Apple, pas seulement sur le téléphone. Calif dit qu’un seul appareil faible met les autres en danger.
- Sur un appareil qui ne peut pas être mis à jour, désactiver la réception dans AirDrop (Receiving Off). Calif dit que cela aide aussi si une clé a été volée auparavant.
- Refuser une demande AirDrop inattendue, même si le nom semble familier.
- Le mode Isolement, un réglage de l’iPhone pour une protection supplémentaire, a fait que le téléphone demandait d’abord dans le test de Calif. La demande pouvait tout de même sembler venir de son propre appareil ou d’un contact.

## Ce qui est contesté ou inconnu

La note d’Apple ne mentionne pas AirDrop. Calif garde pour elle les trois exploits qui ont suivi l’ouverture du fichier ; d’autres ne peuvent donc pas encore vérifier cette partie.

Ce que permet le bug distinct n’est pas clair. Calif le cite parmi les moyens d’obtenir les deux éléments ; The Hacker News le comprend comme un moyen de faire parvenir un fichier sans aucun geste.

## Sources

- Calif, [AirDrop Me If You Can](https://calif.io/research/airdrop), par Stefan Esser, 24 décembre 2026.
- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21 décembre 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21 décembre 2026.
- The Hacker News, [iOS Certificate Flaw Could Let Nearby Attackers Force iPhones to Open AirDrop PDFs Without a Tap](https://thehackernews.com/2026/12/researchers-exploit-ios-certificate.html), 25 décembre 2026.
- BoringSSL, [Apple Advisory: December 21, 2026 (BoringSSL Not Affected)](https://boringssl.googlesource.com/boringssl/+/refs/heads/main/docs/advisories/2026-12-21.md), 21 décembre 2026.
- Apple, [Use AirDrop to send items to nearby Apple devices](https://support.apple.com/en-in/guide/iphone/-iphcd8b9f0af/ios), consulté le 28 décembre 2026.
