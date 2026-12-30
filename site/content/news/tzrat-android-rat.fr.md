---
title: "ESET découvre TZRat, un logiciel malveillant Android qui se fait passer pour Chrome et diffuse l’écran sans le consentement habituel"
date: 2026-12-01
categories: ["malware"]
params:
  head: "TZRat : un malware Android qui se fait passer pour Chrome"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET a trouvé TZRat, un logiciel malveillant qui se fait passer pour le navigateur Chrome, sur des téléphones en Roumanie et aux Émirats arabes unis en septembre et octobre 2026. Grâce au service d’accessibilité, il active « Options pour les développeurs » et « Débogage sans fil », lit le code d’association à l’écran et associe le téléphone à lui-même. Il peut ensuite exécuter des commandes en tant que shell système et diffuser l’écran avec l’outil scrcpy, sans demande de capture d’écran ni icône, et il enregistre les frappes au clavier ainsi que le code PIN ou le schéma de verrouillage."
  why: "Une fois l’association faite, aucune autre demande d’autorisation n’apparaît. Si l’association réussit, un appareil nommé tz-admin@android s’affiche dans les réglages « Débogage sans fil » du téléphone."
  disputed: "On ignore comment TZRat arrive sur les téléphones. ESET n’en a trouvé aucune trace sur Google Play et l’attribue avec une confiance moyenne à un groupe sinophone ; le nom Tianze Technology présent dans son code est celui d’une vraie entreprise, peut-être usurpé. Des panneaux de contrôle de TZRat et du kit d’exploits iOS DarkSword ont été hébergés à la même adresse IP, mais ESET dit n’avoir trouvé aucune preuve solide d’un lien entre les deux."
---

## Contexte

Android Debug Bridge (ADB) est un outil de développement permettant de piloter un téléphone depuis un ordinateur : installer des applis, exécuter des commandes shell, et plus encore. Depuis Android 11, il peut fonctionner en Wi-Fi, mais seulement après une association unique censée nécessiter une personne : passer par plusieurs menus, approuver une invite et saisir sur l’ordinateur un code à six chiffres affiché sur le téléphone. Par ailleurs, Android ne permet normalement à une appli d’enregistrer l’écran qu’après que l’utilisateur a accepté dans une boîte de dialogue, puis affiche une icône d’enregistrement.

## Ce qui s’est passé

Le 1er décembre 2026, ESET a publié son analyse de TZRat, un cheval de Troie d’accès à distance conçu pour voler des informations financières. ESET l’a reçu pour la première fois le 22 septembre 2026 et a vu une autre variante sur des appareils en Roumanie (26 septembre et 3 octobre) et aux Émirats arabes unis (27 septembre). Il se faisait passer pour le navigateur Chrome.

À l’ouverture, TZRat demande à l’utilisateur d’activer pour lui le service d’accessibilité. Une fois l’accès accordé, il recouvre l’écran d’une fausse image de chargement de Chrome et, en dessous, parcourt lui-même les Paramètres : il touche sept fois « Numéro de build » pour déverrouiller les « Options pour les développeurs », active le « Débogage sans fil » et accepte la confirmation, ouvre l’écran d’association, lit le code à six chiffres et associe le téléphone à lui-même, à l’aide d’une bibliothèque d’association qu’il embarque. Il emporte pour cela un lexique en 38 langues et couvre 12 versions de l’interface d’Android.

Une fois associé, sans aucune autre demande d’autorisation, il peut exécuter des commandes shell, toucher l’écran, s’accorder le droit de modifier des paramètres protégés pour pouvoir réactiver son accès d’accessibilité, et garder ADB à l’écoute sur un port fixe qu’il relaie à ses opérateurs. Il exécute scrcpy, un outil open source de recopie d’écran, par ce canal, et diffuse l’écran en direct sans la boîte de dialogue de consentement habituelle ni l’icône d’enregistrement. Il accepte plus de 100 commandes, dont prendre des photos, enregistrer le micro, suivre la localisation, enregistrer les frappes et capturer le code PIN ou le schéma de l’écran de verrouillage. Il recueille les mots de passe saisis dans les applis et peut afficher des pages d’hameçonnage. Il résiste à la suppression en prenant des droits d’administrateur de l’appareil et en utilisant le service d’accessibilité pour annuler les tentatives de désinstallation, et joue un son silencieux pour qu’Android le garde actif.

## Qui est concerné

Les téléphones Android sur lesquels un utilisateur a installé la fausse appli Chrome et lui a accordé le service d’accessibilité. ESET l’a trouvé en Roumanie et aux Émirats ; ESET dit que, vu la variété de ses langues et des versions d’interface couvertes, aucun pays ni aucune grande marque n’est hors de sa portée.

## Ce que l’on peut faire

ESET dit que TZRat n’a jamais été sur Google Play, et que Google Play Protect, activé par défaut sur les appareils Android dotés des services Google Play, protège contre les versions connues. Si l’association a réussi, un appareil nommé tz-admin@android apparaît sous Paramètres, « Options pour les développeurs », « Débogage sans fil », « Appareils associés ». The Hacker News note que, faute de preuve que TZRat ait jamais été sur Google Play, les utilisateurs sont incités par la ruse à l’installer d’ailleurs, par exemple par hameçonnage par SMS, publicités malveillantes ou ingénierie sociale, et que son mode exact de diffusion est inconnu.

## Ce qui est contesté ou inconnu

ESET n’a pas découvert comment TZRat est diffusé. Il l’attribue avec une confiance moyenne à un groupe sinophone, en raison de chaînes de caractères en chinois dans le code et le panneau d’administration. Le code mentionne « Tianze Technology », une entreprise réelle qui ne semble pas vendre d’applis Android ; ESET dit que les opérateurs empruntent peut-être son nom. Des panneaux d’administration de TZRat et un panneau d’administration de DarkSword, une chaîne d’exploits iOS utilisée par plusieurs groupes, étaient hébergés à la même adresse IP sur des ports différents à la mi-2026, mais ESET n’a trouvé aucune preuve solide d’un lien. ESET pense que le serveur utilise peut-être l’IA pour guider le logiciel malveillant à travers des écrans inconnus, mais n’en a aucune preuve.

## Sources

- ESET, [Silent takeover: New Android malware secretly streams screens](https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/), 1er décembre 2026.
- The Hacker News, [New TZRat Android Malware Silently Hijacks Phones and Streams Victims' Screens](https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html), 2 décembre 2026.
