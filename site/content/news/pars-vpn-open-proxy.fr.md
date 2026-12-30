---
title: "Laboratoire de Datapavan : Pars VPN faisait tourner sur le téléphone un proxy ouvert, sans mot de passe, pendant la connexion"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "Pars VPN ouvrait sur le téléphone un proxy sans mot de passe"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Tant que Pars VPN 1.11.1, présent sur Google Play sous le nom Iran IP Connect, était connecté, il faisait tourner sur le téléphone un proxy qui acceptait SOCKS5 et HTTP sur TCP, et SOCKS5 sur UDP, sans mot de passe. Datapavan l’a constaté sur son propre téléphone sous Android 11 le 12 novembre 2026 et l’a signalé à Google Play le 19 décembre. La version 1.11.4, mise à jour le 16 décembre, n’a pas été testée."
  why: "D’autres applis du téléphone pourraient faire passer leur trafic par le serveur de Pars VPN sans vous le demander, et savoir, grâce au port ouvert, que le VPN est actif. Une appli ayant accès à Internet peut atteindre un tel port, mais le laboratoire a testé depuis le shell du téléphone lui-même, pas depuis une seconde appli, et n’a pas vérifié si autre chose est exposé par ce biais. Tant qu’aucune version corrigée n’est connue, ne vous connectez que pendant que vous utilisez l’appli qui en a besoin, déconnectez-vous ensuite et n’installez des applis que depuis des sources de confiance."
  disputed: "L’éditeur n’a pas été prévenu à l’avance : le propriétaire de l’appli n’a pas pu être identifié, le signalement est donc allé à Google Play. L’éditeur ne s’est pas exprimé publiquement."
---

## Contexte

Pars VPN est référencé sur Google Play sous le nom « Iran IP Connect », par le développeur « EverythingStudio ». Sa fiche indique que son but principal est de donner aux utilisateurs une adresse IP iranienne pour qu’ils puissent accéder depuis l’étranger à des sites et services iraniens, comme les banques et les portails publics, et qu’il ne s’agit pas d’un service de VPN classique. Le 19 décembre 2026, la fiche affichait plus de 100 000 téléchargements, des publicités et des achats intégrés. Beaucoup d’applis de VPN font tourner un petit proxy à l’intérieur du téléphone ; quand ce proxy ne demande pas de mot de passe, d’autres applis du même téléphone peuvent l’utiliser. Des ports de proxy locaux sans mot de passe dans des applis de VPN avaient déjà été signalés publiquement, par exemple dans l’outil de suivi des problèmes de v2rayNG en avril 2026.

## Ce qui s’est passé

Le 12 novembre 2026, Datapavan a testé la version 1.11.1 de l’appli, installée depuis Google Play, sur le propre téléphone du projet sous Android 11, l’appli étant connectée en mode VPN. Les tests ont été faits depuis le shell du téléphone lui-même, via l’adresse de bouclage interne du téléphone, et non depuis une seconde appli.

Le constat : tant que Pars VPN est connecté, il fait tourner sur le téléphone un proxy, sur 127.0.0.1 port 1080, qui ne demande aucun mot de passe.

- Il a accepté des connexions SOCKS5 sans mot de passe, même d’un client qui en proposait un.
- Le même port a fonctionné comme proxy HTTP : une requête vers une page de test est passée par le serveur du VPN, et la page est revenue.
- Il a aussi relayé de l’UDP sans mot de passe : une requête DNS vers un résolveur public est passée par le serveur du VPN, et la réponse est revenue.
- Quand une autre appli a pris la main sur le VPN du téléphone, Android a arrêté le VPN de Pars VPN et le port s’est fermé.

Rien dans le menu de l’appli n’active ni ne désactive ce proxy ; il est présent dès que le VPN est connecté.

En vertu de la règle du projet pour les applis dont le propriétaire ne peut pas être identifié (ADR 0064, décision 4), l’éditeur n’a pas été prévenu en premier. Le certificat de signature de l’appli ne nomme personne, et les informations sur le développeur dans la fiche de la boutique n’ont pas pu être reliées au signataire. Le projet a signalé l’appli à Google Play le 19 décembre 2026 via son formulaire de violation des règles, dans la catégorie Device and Network Abuse, sans détails de reproduction, et a publié le constat le même jour. Aucune étape de reproduction n’est publiée.

## Qui est concerné

Les utilisateurs de Pars VPN version 1.11.1 sous Android, tant que le VPN est connecté. La fiche affichait la version 1.11.4, mise à jour le 16 décembre 2026, qui n’a pas été testée.

## Ce que l’on peut faire

La page des constats du projet suggère : ne connectez Pars VPN que lorsque vous utilisez l’appli qui en a besoin, et déconnectez-le ensuite, puisque le port se ferme quand le VPN est coupé ; n’installez des applis que depuis des sources de confiance, puisque d’autres applis du téléphone pourraient utiliser le proxy tant que Pars VPN est actif ; et, si l’appli disparaît de Google Play, n’installez pas de copies provenant de sites ou de canaux inconnus, puisqu’une copie installée continue de fonctionner mais ne reçoit plus de mises à jour. Pour une aide personnelle, le Digital First Aid Kit répertorie des lignes d’assistance gratuites, dont la Digital Security Helpline d’Access Now. Aucune version corrigée n’est connue.

## Ce qui est contesté ou inconnu

Le laboratoire a atteint le port depuis le shell du téléphone. Une appli ordinaire ayant accès à internet peut atteindre le même port de bouclage, c’est ainsi que fonctionne Android, mais aucun test depuis une seconde appli n’a été fait. Non vérifié : les autres versions, dont la 1.11.4 ; si les applis exclues du VPN peuvent atteindre le port ; si d’autres appareils du même réseau Wi-Fi le peuvent ; une connexion SOCKS5 complète en TCP (cette vérification s’est arrêtée au message de salutation) ; et si une appli peut connaître l’adresse du serveur du VPN par ce port. Les tests ont montré que le port fait passer du trafic par le serveur du VPN ; s’il expose autre chose n’a pas été testé. L’éditeur n’a fait aucun commentaire public. Le constat repose sur un téléphone, une version et une journée.

## Sources

- Datapavan, [Pars VPN ("Iran IP Connect") 1.11.1: an open proxy on the phone while it is connected](https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md), 19 décembre 2026.
- Google Play, [fiche d’Iran IP Connect](https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn), consultée le 21 décembre 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 décembre 2026.
- v2rayNG, [ticket #5467](https://github.com/2dust/v2rayNG/issues/5467), avril 2026.
