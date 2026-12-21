---
title: "Laboratoire de Datapavan : Pars VPN faisait tourner sur le téléphone un proxy ouvert, sans mot de passe, pendant la connexion"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Tant que Pars VPN 1.11.1, présent sur Google Play sous le nom Iran IP Connect, était connecté, il faisait tourner sur le téléphone un proxy qui acceptait SOCKS5 et HTTP sur TCP, et SOCKS5 sur UDP, sans mot de passe. Datapavan l’a constaté sur son propre téléphone sous Android 11 le 12 novembre 2026 et l’a signalé à Google Play le 19 décembre. La version 1.11.4, mise à jour le 16 décembre, n’a pas été testée."
  why: "D’autres applis du téléphone pourraient faire passer leur trafic par le serveur de Pars VPN sans vous le demander, et savoir, grâce au port ouvert, que le VPN est actif. Une appli ayant accès à Internet peut atteindre un tel port, mais le laboratoire a testé depuis le shell du téléphone lui-même, pas depuis une seconde appli, et n’a pas vérifié si autre chose est exposé par ce biais. Tant qu’aucune version corrigée n’est connue, ne vous connectez que pendant que vous utilisez l’appli qui en a besoin, déconnectez-vous ensuite et n’installez des applis que depuis des sources de confiance."
  disputed: "L’éditeur n’a pas été prévenu à l’avance : le propriétaire de l’appli n’a pas pu être identifié, le signalement est donc allé à Google Play. L’éditeur ne s’est pas exprimé publiquement."
---
