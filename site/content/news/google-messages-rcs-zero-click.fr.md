---
title: "Google Messages pouvait exécuter le code d’un attaquant par RCS, sans aucun toucher ; Google a fermé la porte d’entrée"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "Google Messages : faille RCS zéro clic pour exécuter du code"
  source: "Tower of Hanoi"
  link: "https://towerofhanoi.it/writeups/google-messages-rcs-rce/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html"
  what: "Le 21 décembre, le chercheur en sécurité Gabriele Digregorio a publié une attaque dans laquelle des messages envoyés par RCS, le successeur du SMS, exécutaient du code dans Google Messages sur un téléphone Android sans que son propriétaire touche ou ouvre quoi que ce soit. L’appli enregistrait un fichier reçu sous le nom donné par l’expéditeur, sans vérifier que ce nom restait dans le dossier des pièces jointes. L’expéditeur pouvait ainsi déposer des fichiers ailleurs dans le stockage privé de l’appli, que le contrôle antispam de l’appli elle-même chargeait ensuite. Le chercheur a mis au point et testé l’attaque sur un Pixel 9 Pro XL et l’a signalée à Google le 2 septembre 2026."
  why: "Google Messages télécharge par défaut les pièces jointes RCS en arrière-plan ; un fichier peut donc arriver avant l’ouverture de la conversation. D’après la lecture que le chercheur fait des builds ultérieurs, Google a fermé la porte d’entrée et fait en sorte que l’appli refuse les deux types de fichiers dont l’attaque dépendait. Le correctif arrive avec l’appli, et non avec une mise à jour de sécurité d’Android ; The Hacker News dit donc que le seul moyen de l’obtenir est de garder Google Messages à jour depuis le Play Store."
  disputed: "Aucune des deux sources ne signale d’attaque réelle ayant utilisé cette méthode. Le chercheur dit que la dernière étape ne réussit pas à chaque fois et que deux des failles sous-jacentes sont toujours dans l’appli ; The Hacker News note toutefois que son attaque ne les atteignait que par l’entrée désormais fermée. La version qui a apporté chaque correctif est sa propre reconstitution ; il dit que Google n’a répondu ni à cette question ni à celle des numéros CVE qui couvriraient les failles."
---

## Contexte

RCS est une norme de messagerie destinée à remplacer le SMS et le MMS, avec des discussions de groupe, des accusés de lecture et le partage de fichiers. Google Messages l’active de lui-même là où le téléphone et le réseau le permettent. L’appli contrôle aussi sur le téléphone si des messages et des numéros relèvent du spam, avec de petits programmes et des modèles qu’elle télécharge séparément de l’appli elle-même.

Une attaque zéro clic est une attaque qui ne nécessite aucun toucher ni aucune réponse de sa cible.

## Ce qui s’est passé

Le 21 décembre 2026, Gabriele Digregorio a publié les détails sur le site de Tower of Hanoi. L’attaque enchaîne plusieurs faiblesses :

1. L’attaquant envoie par RCS des fichiers dont le nom contient des caractères de chemin. Google Messages reprenait le nom tel quel et écrivait les fichiers hors du dossier des pièces jointes, dans d’autres parties de son stockage privé.
2. Deux de ces fichiers se présentent comme des copies de sauvegarde de réglages qui indiquent à l’appli quels composants du contrôle antispam charger. La fois suivante où Android relance l’appli, les réglages falsifiés remplacent les vrais.
3. Un simple message texte venant d’un numéro absent des contacts lance le contrôle antispam, qui charge les fichiers déposés.
4. Un petit script s’exécute d’abord, dans un interpréteur intégré à l’appli. Une faille de mémoire dans le code qui traite les modèles laisse ensuite le programme de l’attaquant s’exécuter dans Google Messages.

La dernière étape dépend de la façon dont la mémoire se trouve organisée, et peut donc échouer. Les fichiers déposés survivent cependant à un plantage, et un autre message ordinaire suffit pour réessayer. Selon l’article du chercheur, il faut effacer les données de l’appli pour s’en débarrasser.

Les noms piégés ne peuvent pas être envoyés depuis l’appli Google Messages elle-même, qui en retire les caractères de chemin. Le chercheur a envoyé les fichiers directement par les services RCS de Google, avec un compte RCS en état de marche.

Il a signalé l’attaque le 2 septembre 2026. Google a accepté le signalement le 23 septembre et accordé le 19 novembre une prime de 5 000 dollars pour sa nouveauté. Il dit que Google lui a aussi indiqué avoir retiré l’interpréteur de scripts à la suite de ce signalement.

## Qui est concerné

L’attaque complète a été conçue pour une seule combinaison et testée sur elle : un Pixel 9 Pro XL avec Android 17, le correctif de sécurité du 5 août 2026 et un build de Google Messages de la fin août 2026. En lisant le code, le chercheur a aussi trouvé la première faille dans un build de Google Messages pour les montres Wear OS, mais il n’y a pas essayé le reste. L’attaque s’arrête dans le processus de Google Messages ; l’article ne montre aucune étape au-delà.

## Ce que l’on peut faire

Garder Google Messages à jour depuis le Play Store. The Hacker News dit que les téléphones où les mises à jour automatiques sont activées ont déjà les correctifs, et qu’une mise à jour de sécurité d’Android ne les apporte pas.

Selon le chercheur, le contrôle des noms de fichiers a d’abord été livré derrière un interrupteur que Google commande depuis ses serveurs, puis il est devenu permanent. Pour les builds corrigés, il ne donne que des codes de version internes : 328483063 pour le contrôle permanent, et 329290063 pour le build qui refuse les deux types de fichiers.

## Ce qui est contesté ou inconnu

Aucune des deux sources ne signale d’attaque contre de vraies personnes. Le chercheur a comparé 47 builds publics avec l’aide d’un modèle d’IA et présente la chronologie obtenue comme établie au mieux de ses moyens ; il dit que Google n’a pas répondu quand il a demandé quelles versions contenaient les correctifs. Il dit aussi qu’une deuxième faille de chemin de fichier et la faille de mémoire restent dans l’appli. The Hacker News ajoute que l’attaque n’atteignait ces deux failles que par la première, qui est corrigée.

Aucun numéro CVE n’a été attribué, selon The Hacker News. Le chercheur garde pour l’instant son code d’attaque privé et compte le publier dans les semaines à venir. Aucune des deux sources ne contient de déclaration de Google.

## Sources

- Tower of Hanoi, [From RCS Path Traversal to Zero-Click RCE in Google Messages](https://towerofhanoi.it/writeups/google-messages-rcs-rce/), par Gabriele Digregorio, 21 décembre 2026.
- The Hacker News, [Researcher Chains RCS Attachment Flaw to Zero-Click Code Execution in Google Messages](https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html), 21 décembre 2026.
