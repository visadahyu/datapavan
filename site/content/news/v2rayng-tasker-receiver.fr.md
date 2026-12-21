---
title: "Le code de v2rayNG laisse toujours n’importe quelle appli du téléphone arrêter ou lancer son VPN, après que son auteur a refusé un correctif proposé"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG sur GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "Le récepteur de v2rayNG destiné à Tasker, une appli d’automatisation, est ouvert à toutes les applis du téléphone et ne demande aucune autorisation : n’importe quelle appli installée peut donc, d’après son code, couper ou activer le VPN de v2rayNG. Datapavan a lu le 19 décembre le code source public de l’auteur : le code le plus récent, la préversion 2.4.7 du 18 décembre, et la dernière version complète, la 2.3.15, le contiennent toujours. Une pull request qui aurait permis aux utilisateurs de choisir les applis autorisées à le piloter a été ouverte en septembre et fermée sans être fusionnée le 28 novembre."
  why: "Si une autre appli coupe le VPN, vos applis se connectent sans lui, sauf si le réglage d’Android « Bloquer les connexions sans VPN » est activé. Les utilisateurs peuvent activer « VPN permanent » et ce réglage pour v2rayNG, et n’installer des applis que depuis des sources de confiance. L’effet a été lu dans le code, pas testé sur un téléphone."
  disputed: "L’auteur, 2dust, a répondu en septembre que le changement ajouterait une restriction non souhaitée, que peu d’utilisateurs se servent de l’automatisation et que ceux qui ne le comprendraient pas ne pourraient plus s’en servir. L’auteur de la pull request a écrit, en citant un rapport confidentiel dont la source n’a pas été révélée, que deux applis liées au gouvernement en Russie utilisent déjà la commande d’arrêt ; Datapavan n’en a vu aucune preuve."
---
