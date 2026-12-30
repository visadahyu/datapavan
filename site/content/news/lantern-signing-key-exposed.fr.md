---
title: "Lantern VPN : la clé de signature de son appli Android exposée"
date: 2026-12-23
categories: ["vpns", "flaws"]
params:
  head: "Lantern VPN : clé de signature de l’appli Android exposée"
  source: "Lantern (GitHub)"
  link: "https://github.com/getlantern/lantern/pull/9435"
  source2: "Privacy Affairs"
  link2: "https://www.privacyaffairs.com/lantern-vpn-data-breach/"
  what: "La clé qui signe l’appli Android de Lantern, un VPN servant à contourner la censure d’internet, a été exposée lors d’une intrusion en décembre, comme le montrent les notes des développeurs eux-mêmes sur GitHub. Ni Privacy Affairs ni The Hacker News n’ont trouvé de signe que quelqu’un s’en soit servi pour fabriquer un faux Lantern. Une nouvelle clé Android ne sert jusqu’ici qu’aux envois vers Google Play. Les fichiers APK proposés en téléchargement direct gardent pour l’instant la clé exposée, car les applis installées doivent d’abord apprendre à en accepter une autre. Des adresses e-mail d’utilisateurs auraient aussi été copiées, mais cela repose sur le résumé d’un e-mail de Lantern fait par un utilisateur de forum, que Privacy Affairs relaie sans avoir vu l’e-mail lui-même."
  why: "Android n’accepte une mise à jour que si elle est signée avec la même clé que l’appli déjà installée. Quiconque détient la clé exposée pourrait signer un faux Lantern qu’un téléphone prendrait pour une vraie mise à jour d’une copie signée avec cette clé. Tant que Lantern n’est pas passé à une nouvelle clé, une signature qui correspond ne prouve pas grand-chose, et ce qui compte est la provenance du fichier."
  disputed: "Au 29 décembre, Lantern n’avait publié aucun rapport public sur l’incident, écrit The Hacker News. On ne sait pas qui s’est introduit. Selon la note d’un développeur, n’importe qui pouvait apparemment écrire dans l’espace de stockage des téléchargements de Lantern jusqu’au 19 décembre ; aucun fichier modifié n’a été identifié, et la vérification des fichiers servis pendant cette période figure sur la liste des développeurs."
---

## Contexte

Le code de Lantern est développé en public sur GitHub, on peut donc y suivre la remise en ordre après l’intrusion.

Celui qui crée une appli Android signe chaque version avec une clé secrète. Quand une mise à jour arrive, le téléphone compare sa signature à celle de l’appli installée et refuse la mise à jour si les deux ne correspondent pas.

## Ce qui s’est passé

**L’intrusion.** Une note du 21 décembre dit qu’un attaquant avait lu ce mois-là un coffre de secrets de Lantern. La clé de ses paquets Linux s’y trouvait ; elle a été remplacée le 21 décembre.

**La clé Android.** Le 23 décembre, un développeur a écrit que la clé de publication Android avait elle aussi été exposée. Depuis ce jour, Google Play n’accepte les envois de Lantern qu’avec une nouvelle clé. Le changement ne concerne que ces envois, note The Hacker News. Les APK proposés en téléchargement direct sont toujours signés avec la clé exposée : le module de mise à jour de l’appli rejette toute autre clé, un changement soudain priverait donc ces utilisateurs de mises à jour. Le passage à une nouvelle clé demande une étape à part, dit la note. Privacy Affairs et The Hacker News ont vérifié la version de test du 27 décembre, et elle portait encore l’ancienne signature.

**Le stockage des téléchargements.** Une autre note dit que l’espace en ligne contenant les installateurs de Lantern était apparemment ouvert en écriture à tous jusqu’au 19 décembre. Quelqu’un qui n’était pas connecté a fermé cet accès en écriture ce jour-là. La note ne relie pas cela à l’intrusion. Le 28 décembre, Privacy Affairs a comparé les huit installateurs actuels du site de Lantern avec les copies sur GitHub et les a trouvés identiques. Il ajoute que cela ne peut pas montrer ce que le stockage servait auparavant.

**Les données des utilisateurs.** Selon le résumé de l’utilisateur du forum, l’attaquant est entré par l’ordinateur d’un employé les 15 et 16 décembre, et Lantern s’en est aperçu le 18 décembre. Des adresses e-mail, des identifiants de compte, l’état de l’abonnement, les réglages de langue et les dates de première et de dernière utilisation auraient été copiés. Le résumé ne mentionne ni mots de passe, ni données de paiement, ni historique de navigation parmi les données copiées.

## Qui est concerné

Les personnes qui ont Lantern sur Android ; les conseils ci-dessous s’adressent à elles toutes. D’après la note de Lantern, les APK proposés en téléchargement direct, que l’on prend sur le site de Lantern ou sur GitHub et que l’on installe soi-même, gardent la clé exposée. The Hacker News n’a trouvé dans les notes aucune mention d’une clé de signature exposée pour Windows, macOS ou iOS.

Si le résumé est exact, les personnes qui ont donné une adresse e-mail à Lantern sont aussi concernées. La version gratuite fonctionne sans compte, écrit Privacy Affairs.

## Ce que l’on peut faire

Privacy Affairs donne les conseils suivants, et The Hacker News dit la même chose sur les deux premiers points :

- N’obtenir Lantern et ses mises à jour qu’à un endroit officiel : Google Play, lantern.io ou la page de Lantern sur GitHub.
- N’installer aucun APK de Lantern venu d’une discussion, d’un e-mail ou d’un site de partage de fichiers, même si le téléphone l’accepte comme mise à jour.
- Ne pas cliquer sur les liens dans des e-mails à propos de Lantern. D’après le résumé, le véritable e-mail n’en contient aucun, et Lantern ne demande jamais de mots de passe ni de données de paiement par e-mail.
- Les personnes pour qui un lien avec Lantern est un danger peuvent supprimer ses e-mails, y compris l’avis sur l’intrusion, et vider la corbeille. Ce serait le conseil de Lantern lui-même. Cela aide si quelqu’un fouille la boîte de réception ou le téléphone, mais ne retire personne d’une liste copiée.

Une vérification qui compare les signatures, y compris celle de Datapavan, ne peut pas distinguer par la seule clé un faux signé avec la clé exposée de la véritable appli.

## Ce qui est contesté ou inconnu

Ce qui a été pris dans la base de données des utilisateurs n’est connu que par le résumé de l’utilisateur du forum, qui ne donne aucun nombre de personnes touchées. Privacy Affairs dit que rien ne prouve qu’un gouvernement possède la liste.

On ne sait pas si Lantern a vérifié les anciens fichiers de téléchargement. Privacy Affairs n’a connaissance d’aucune copie modifiée. Aux personnes à haut risque qui ont installé Lantern depuis son site avant le 19 décembre, il suggère d’utiliser un autre outil jusqu’à ce que Lantern le précise.

## Sources

- Lantern, [android: sign the Play bundle with the new upload key](https://github.com/getlantern/lantern/pull/9435), 23 décembre 2026.
- Privacy Affairs, [Lantern VPN Breach: App Signing Key Exposed, Users Told Emails Were Taken](https://www.privacyaffairs.com/lantern-vpn-data-breach/), 28 décembre 2026.
- The Hacker News, [Lantern VPN Breach Exposed Android and Linux Signing Keys, Direct APK Downloads Still Use One](https://thehackernews.com/2026/12/lantern-vpn-breach-exposed-android-and.html), 29 décembre 2026.
- Lantern, [ci: publish releases to S3 via a GitHub OIDC role](https://github.com/getlantern/lantern/pull/9430), 21 décembre 2026.
- Lantern, [feat: ship the apt keyring with the old and new repo signing keys](https://github.com/getlantern/lantern-server-manager/pull/37) et [feat: trust only the new repo signing key](https://github.com/getlantern/lantern-server-manager/pull/38), 21 décembre 2026.
- Android Developers, [Sign your app](https://developer.android.com/studio/publish/app-signing), consulté le 30 décembre 2026.
