---
title: "WhatsApp cessera de fonctionner dès janvier sur les iPhone à iOS vulnérable"
date: 2026-12-16
categories: ["flaws", "malware"]
params:
  head: "WhatsApp : fin en janvier sur les iPhone à iOS vulnérable"
  source: "WhatsApp Help Center"
  link: "https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/"
  what: "Une page d’aide de WhatsApp mise à jour en décembre 2026 indique qu’à partir de janvier l’appli cessera de fonctionner sur les iPhone dotés d’une version vulnérable d’iOS jusqu’à la mise à jour d’iOS. Les équipes de sécurité de WhatsApp ont trouvé un logiciel malveillant qui infecte les iPhone aux versions d’iOS anciennes, et il suffit de visiter un site web infecté. WhatsApp déconnecte déjà les personnes dont le compte montre des signes d’intrusion et en avertit d’autres dans l’appli. Mettre à jour WhatsApp ne résout pas le problème, car la faille est dans iOS."
  why: "WhatsApp dit que des attaquants peuvent prendre le contrôle de n’importe quelle appli sur un téléphone infecté ; le danger dépasse donc WhatsApp. Le remède est la mise à jour d’Apple, qui existe même pour des modèles aussi anciens que l’iPhone 6s. Mieux vaut faire d’abord une sauvegarde et ne pas supprimer WhatsApp pour libérer de l’espace : l’historique des discussions peut être perdu."
  disputed: "La page de WhatsApp ne dit pas quelles versions d’iOS elle juge vulnérables, combien de personnes ont été attaquées ni qui est derrière. Elle ne donne aucun jour de janvier et porte seulement la mention « Updated December 2026 » (mis à jour en décembre 2026) ; le plus ancien texte trouvé qui cite la phrase sur janvier est un guide du 16 décembre. WABetaInfo, un site qui suit WhatsApp, énumère des versions ; la page de WhatsApp ne donne pas une telle liste."
---

## Contexte

Deux kits d’attaque prêts à l’emploi, Coruna et DarkSword, s’en prennent aux iPhone par des pages web. Coruna fonctionne sur iOS 13.0 à 17.2.1 et DarkSword sur iOS 18.4 à 18.7. La page de WhatsApp ne nomme aucun kit, mais The Hacker News rapporte qu’un porte-parole de WhatsApp a désigné ces deux-là comme la principale préoccupation.

Le fondateur de Telegram, Pavel Durov, avait lancé un avertissement semblable le 27 novembre : ouvrir un site web peut suffire à se faire pirater. Il disait que Telegram l’envoyait à ses utilisateurs dont la version d’iOS est ancienne.

## Ce qui s’est passé

Le 30 novembre 2026, le responsable de WhatsApp, Kunal Shah, a demandé aux utilisateurs d’iPhone de mettre à jour iOS. Les pages d’aide disaient alors que toutes les personnes ayant une version vulnérable devraient faire la mise à jour « over the coming weeks » (dans les semaines à venir). La page dit maintenant « From January » (à partir de janvier) : avec une version vulnérable, WhatsApp cessera de fonctionner jusqu’à la mise à jour. Les comptes exposés à un risque immédiat peuvent être déconnectés plus tôt, et les nouveaux comptes auront eux aussi besoin d’une version sûre d’iOS.

WABetaInfo rapporte que l’avertissement dans l’appli apparaît en haut de l’onglet « Discussions ».

## Qui est concerné

Les iPhone dont l’iOS n’a pas été mis à jour. WABetaInfo donne ces versions comme vulnérables : iOS 15 à 15.8.6, 16.0 à 16.7.14, 17 à 17.4.4 et 18.4 à 18.7.6.

Les versions les plus récentes de la liste d’Apple, consultée le 25 décembre 2026, sont :

- iOS 27.3.1 pour l’iPhone 11 et les modèles ultérieurs ;
- iOS 18.7.13 pour les iPhone XS, XS Max et XR ;
- iOS 16.7.16 pour les iPhone 8, 8 Plus et X ;
- iOS 15.8.8 pour l’iPhone 6s, l’iPhone 7 et le premier iPhone SE.

Un iPhone 6 ou plus ancien ne peut plus faire fonctionner WhatsApp, selon un guide de Digital Boom, car l’appli demande iOS 15.5 ou ultérieur.

## Ce que l’on peut faire

- Faire d’abord une sauvegarde. Apple conseille de sauvegarder l’appareil sur iCloud ou sur un ordinateur avant une mise à jour. WhatsApp peut aussi sauvegarder lui-même les discussions : Paramètres, « Discussions », « Sauvegarde des discussions », « Sauvegarder maintenant ». Pour une sauvegarde des discussions sur iCloud, toutefois, la page de WhatsApp cite le dernier iOS parmi les conditions.
- Sur l’iPhone, ouvrir Réglages, « Général », « Mise à jour logicielle » et installer la mise à jour proposée. Digital Boom met en garde contre les liens vers une « mise à jour iOS » dans une discussion, un SMS ou un e-mail.
- Si l’espace manque, regarder dans Réglages, « Général », « Stockage de l’iPhone » et supprimer les applis, photos ou vidéos dont on n’a plus besoin. WhatsApp dit de ne supprimer ni WhatsApp ni ses données, car l’historique des discussions peut être perdu. L’iPhone peut aussi être mis à jour avec un ordinateur.
- Si la mise à jour ne peut pas être installée pour l’instant, Apple suggère le mode Isolement, quand l’iPhone en dispose. La page d’Apple d’avril 2026 dit qu’il protège contre les attaques web signalées à l’époque, même avec un ancien logiciel, mais qu’il faut tout de même mettre iOS à jour dès que possible. La page de WhatsApp ne dit pas qu’il permet à l’appli de continuer à fonctionner.
- Dans WhatsApp, vérifier les appareils connectés au compte et activer la vérification en deux étapes.

## Ce qui est contesté ou inconnu

WhatsApp ne nomme pas la faille et dit seulement qu’elle est dans iOS et non dans WhatsApp. La page dit « January » sans année ; janvier 2027 se déduit de sa mention « Updated December 2026 ».

Les plages de WABetaInfo sont sa propre liste et ne coïncident pas avec celles que des chercheurs donnent pour les deux kits. Si le dernier iOS est installé et que l’avertissement reste, dit WABetaInfo, il se peut qu’Apple ne fournisse plus de mises à jour de sécurité pour cet iPhone.

## Sources

- WhatsApp Help Center, [How to protect your account from malware](https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en), mis à jour en décembre 2026, consulté le 25 décembre 2026.
- BleepingComputer, [WhatsApp blocks logins on iPhones running older iOS versions](https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/), 2 décembre 2026.
- WhatsApp Help Center, [About prompts to update iOS version on WhatsApp](https://faq.whatsapp.com/2360246068136496/?cms_platform=iphone&lang=en), mis à jour en décembre 2026, consulté le 25 décembre 2026.
- The Hacker News, [WhatsApp to Force iPhone Users to Update iOS as Website-Based Malware Attacks Spread](https://thehackernews.com/2026/12/whatsapp-to-force-iphone-users-to.html), 1er décembre 2026.
- WABetaInfo, [WhatsApp sends a security alert for users on older iOS versions](https://wabetainfo.com/whatsapp-sends-a-security-alert-for-users-on-older-ios-versions/), 3 décembre 2026.
- Apple, [Apple security releases](https://support.apple.com/en-us/100100), consulté le 25 décembre 2026.
- Apple, [Update iOS to protect your iPhone from web attacks](https://support.apple.com/en-us/126776), 14 avril 2026.
- Apple, [Update your iPhone or iPad](https://support.apple.com/en-us/118575), consulté le 25 décembre 2026.
- WhatsApp Help Center, [How to back up your chat history](https://faq.whatsapp.com/481135090640375/?cms_platform=iphone&lang=en), consulté le 25 décembre 2026.
- Digital Boom, [WhatsApp Says iOS Update Required: Fix It Before January](https://adigitalboom.com/guides/whatsapp-ios-update-required/), 16 décembre 2026.
- Pavel Durov, [message sur Telegram](https://t.me/durov/575), 27 novembre 2026.
