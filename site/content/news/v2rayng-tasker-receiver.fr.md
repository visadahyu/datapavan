---
title: "Le code de v2rayNG laisse toujours n’importe quelle appli du téléphone arrêter ou lancer son VPN, après que son auteur a refusé un correctif proposé"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "Le code de v2rayNG laisse toute appli arrêter son VPN"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG sur GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "Le récepteur de v2rayNG destiné à Tasker, une appli d’automatisation, est ouvert à toutes les applis du téléphone et ne demande aucune autorisation : n’importe quelle appli installée peut donc, d’après son code, couper ou activer le VPN de v2rayNG. Datapavan a lu le 19 décembre le code source public de l’auteur : le code le plus récent, la préversion 2.4.7 du 18 décembre, et la dernière version complète, la 2.3.15, le contiennent toujours. Une pull request qui aurait permis aux utilisateurs de choisir les applis autorisées à le piloter a été ouverte en septembre et fermée sans être fusionnée le 28 novembre."
  why: "Si une autre appli coupe le VPN, vos applis se connectent sans lui, sauf si le réglage d’Android « Bloquer les connexions sans VPN » est activé. Les utilisateurs peuvent activer « VPN permanent » et ce réglage pour v2rayNG, et n’installer des applis que depuis des sources de confiance. L’effet a été lu dans le code, pas testé sur un téléphone."
  disputed: "L’auteur, 2dust, a répondu en septembre que le changement ajouterait une restriction non souhaitée, que peu d’utilisateurs se servent de l’automatisation et que ceux qui ne le comprendraient pas ne pourraient plus s’en servir. L’auteur de la pull request a écrit, en citant un rapport confidentiel dont la source n’a pas été révélée, que deux applis liées au gouvernement en Russie utilisent déjà la commande d’arrêt ; Datapavan n’en a vu aucune preuve."
---

## Contexte

v2rayNG, du développeur 2dust, est un client V2Ray open source pour Android qui prend en charge les cœurs Xray et v2fly, publié sur GitHub. Comme beaucoup d’applis, il peut être piloté par des applis d’automatisation comme Tasker, au moyen d’un « récepteur » : une partie de l’appli qui accepte des messages, appelés broadcasts, provenant d’autres applis. Android permet à une appli de déclarer ce récepteur ouvert à toutes les applis, ou d’exiger une autorisation pour que seules des applis choisies puissent l’utiliser.

## Ce qui s’est passé

Le 7 septembre 2026, un contributeur a ouvert la pull request #6206 dans le dépôt de v2rayNG. Elle indiquait que le récepteur Locale/Tasker exporté accepte les commandes de démarrage et d’arrêt d’autres applis installées sans autorisation, si bien qu’une appli sans rapport peut arrêter le VPN de l’utilisateur, et proposait un réglage, désactivé par défaut, pour choisir quelles applis d’automatisation peuvent piloter v2rayNG. Le 11 septembre, 2dust a répondu en chinois ; selon la lecture du projet : merci, mais bien que le changement vise la sécurité, il ajoute une restriction artificielle non souhaitée ; peu d’utilisateurs se servent de l’automatisation, et le changement laisserait les utilisateurs qui ne le comprennent pas dans l’incapacité de s’en servir. 2dust a fermé la pull request sans la fusionner le 28 novembre 2026.

Comme la faille était déjà publique avec la réponse de l’éditeur, aucun signalement privé n’était nécessaire selon les règles du projet (ADR 0064). Le 19 décembre 2026, Datapavan a lu le code source public de l’éditeur via l’API de GitHub : le code le plus récent, le commit c149b06 du 18 décembre, la préversion 2.4.7, et la dernière version complète, la 2.3.15 du 1er novembre 2026. Il a constaté ce qui suit :

- Le manifeste de l’appli déclare le récepteur com.v2ray.ang.receiver.TaskerReceiver comme exporté, pour l’action de plug-in Locale/Tasker, sans aucune autorisation.
- Le récepteur lit un interrupteur et un profil dans le broadcast. Interrupteur désactivé, il arrête le service de v2rayNG ; activé, il lance le profil sélectionné, ou un autre profil enregistré désigné par son identifiant. Il ne vérifie pas qui a envoyé le broadcast.
- La version 2.3.15 le déclare de la même façon ; le projet avait aussi lu en novembre le manifeste livré de la version 2.3.14, avec le même résultat.

Ainsi, d’après le code, n’importe quelle appli installée sur le téléphone, sans aucune autorisation propre, peut envoyer ce broadcast et couper, ou activer, le VPN de v2rayNG. Cela a été lu dans le code source, pas essayé sur un téléphone.

## Qui est concerné

Les utilisateurs de v2rayNG sous Android, dans les versions lues, et peut-être les forks qui contiennent le même récepteur, qui n’ont pas été vérifiés. Si une autre appli coupe le VPN, les applis de l’utilisateur se connectent alors directement, sans le VPN, sauf si le réglage d’Android « Bloquer les connexions sans VPN » les en empêche. Une autre appli pourrait aussi lancer le VPN, ou le faire passer à un autre profil enregistré si elle connaît l’identifiant de ce profil.

## Ce que l’on peut faire

La page des constats du projet suggère : dans les paramètres VPN d’Android (sur beaucoup de téléphones Réseau, puis VPN, puis la roue dentée à côté de v2rayNG ; l’emplacement varie selon le fabricant), activez « VPN permanent » et « Bloquer les connexions sans VPN », qu’Android a conçus pour que les applis ne puissent pas se connecter tant qu’aucun VPN n’est actif ; surveillez l’icône de clé du VPN et la notification de v2rayNG, car leur disparition signifie que le VPN est coupé ; et n’installez des applis que depuis des sources de confiance. Il n’a pas été testé si le réglage de blocage tient quand v2rayNG est arrêté de cette façon.

## Ce qui est contesté ou inconnu

L’éditeur juge la restriction non souhaitée, comme indiqué plus haut. L’auteur de la pull request a écrit qu’un rapport confidentiel, dont la source n’a pas été révélée, indique que deux applis liées au gouvernement en Russie détectent déjà v2rayNG et lui envoient la commande d’arrêt ; la pull request elle-même dit que sa reproduction montre le mécanisme, pas qui l’utilise. Datapavan n’a vu aucune preuve d’une telle utilisation. Non vérifié : l’effet sur un téléphone, si « démarrer » fonctionne en arrière-plan sous Android 12 et versions ultérieures, et les forks de v2rayNG. Un signalement distinct concernant un autre composant exporté, le ticket #6231, a été fermé comme non planifié le 7 décembre 2026.

## Sources

- Datapavan, [v2rayNG: in its source, any app on the phone can stop or start its VPN through its Tasker receiver](https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md), 19 décembre 2026.
- v2rayNG sur GitHub, [pull request #6206: Add per-app access control for remote automation](https://github.com/2dust/v2rayNG/pull/6206), ouverte le 7 septembre 2026, fermée le 28 novembre 2026.
- v2rayNG sur GitHub, [le code du récepteur au commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/receiver/TaskerReceiver.kt#L21-L41) et [sa déclaration dans le manifeste](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/AndroidManifest.xml#L393-L401).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 décembre 2026.
