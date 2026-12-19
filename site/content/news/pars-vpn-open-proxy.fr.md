---
title: "Laboratoire de Datapavan : Pars VPN laissait n’importe quelle appli du téléphone utiliser sa connexion sans mot de passe"
date: 2026-12-19
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Tant que Pars VPN 1.11.1, présent sur Google Play sous le nom Iran IP Connect, était connecté, il faisait tourner sur le téléphone un proxy qui acceptait SOCKS5 et HTTP sur TCP, et SOCKS5 sur UDP, sans mot de passe. Datapavan l’a constaté sur son propre téléphone sous Android 11 le 12 novembre 2026 et l’a signalé à Google Play le 19 décembre. La version 1.11.4, proposée depuis le 16 décembre, n’a pas été testée."
  why: "N’importe quelle autre appli du téléphone peut faire passer son trafic par le serveur de Pars VPN sans vous le demander, et savoir que le VPN est actif ; d’après les tests, elle ne peut pas lire ainsi vos messages ni vos fichiers. Tant qu’aucune version corrigée n’est connue, ne vous connectez que pendant que vous utilisez l’appli qui en a besoin, déconnectez-vous ensuite et n’installez des applis que depuis des sources de confiance."
  disputed: "L’éditeur n’a pas été prévenu à l’avance : on n’a pas pu vérifier qui publie l’appli, et on ne peut pas exclure que le proxy soit délibéré. L’éditeur ne s’est pas exprimé publiquement."
---
