---
title: "Laboratoire de Datapavan : l’appli bancaire Blu a lu le presse-papiers à son ouverture et contacté deux services marketing"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  head: "L’appli bancaire Blu a lu le presse-papiers à l’ouverture"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "Sur le téléphone du projet, sous Android 11, la version 3.11.0.40 de Blu, l’appli de la banque numérique de Bank Saman, a lu le presse-papiers à son ouverture ; Android 11 n’affiche aucun avertissement dans ce cas. Pendant son utilisation, elle s’est connectée à WebEngage, un service d’analyse marketing, et à AdTrace, un service d’attribution des installations, en plus du serveur de la banque. Sa version publiée contient aussi des serveurs de développement et de test et un réglage de rapports de plantage qui pointe vers un serveur de développement, et son code peut lire les identifiants de l’appareil, la position et les contacts, et vérifie la présence du root, d’un VPN, d’un émulateur et de services d’accessibilité. Ces derniers points ont été lus dans son code, pas observés en fonctionnement."
  why: "Elle peut lire tout ce qui a été copié avant son ouverture, comme un mot de passe ou un code à usage unique, et Android 11 et les versions antérieures ne le signalent pas. Vider le presse-papiers avant de l’ouvrir et garder la position et les contacts refusés limitent ce qu’elle peut obtenir ; réinitialiser l’identifiant publicitaire limite ce que les services de publicité et de marketing peuvent relier d’une appli à l’autre."
  disputed: "La banque n’a pas été interrogée, comme le prévoit la règle publiée de Datapavan pour le comportement propre d’une appli. Le test porte sur une version, sur un téléphone, le 12 novembre 2026 ; la version actuelle, la 3.12.0.43, n’a pas été testée."
---

## Contexte

Blu est l’appli de Blu Bank, une banque numérique de Bank Saman. Datapavan étudie le comportement des applis Android sur un téléphone, et ses règles sur les constats concernant les applis d’autres éditeurs (ADR 0064) prévoient que le comportement propre d’une appli, par exemple ce qu’elle collecte, où elle l’envoie et ce qu’elle vérifie sur le téléphone, est publié directement, quel que soit l’éditeur. Ce constat est de ce type, la banque n’a donc pas été interrogée avant publication.

## Ce qui s’est passé

Le 12 novembre 2026, le projet a testé la version 3.11.0.40 de Blu (paquet com.samanpr.blu), installée à partir d’un fichier, sur son propre téléphone sous Android 11. Il a regardé deux fois : une fois à l’ouverture de l’appli, et une fois pendant environ deux minutes d’utilisation. Les connexions réseau ont été lues dans les tables de sockets du téléphone lui-même et, lors du premier examen, dans la partie réseau du projet ; l’usage du presse-papiers par l’appli a été lu dans le registre qu’Android tient de l’accès de chaque appli aux opérations protégées. Le fichier d’installation de l’appli a aussi été lu sur un ordinateur, sans jamais y être exécuté.

Ce qui a été vu :

- **Le presse-papiers.** Lors du second examen, le registre d’Android datait la dernière lecture du presse-papiers par Blu au moment de son ouverture ; elle ne l’a pas relu pendant les deux minutes d’utilisation. Android 11 n’affiche aucune notification quand une appli lit le presse-papiers. Ce que Blu fait de ce qu’elle lit n’a pas été observé.
- **Deux services marketing.** Pendant l’utilisation, Blu s’est connectée au serveur de la banque elle-même ainsi qu’à WebEngage, un service d’analyse marketing, et à AdTrace, un service d’attribution des installations. Une nouvelle connexion à WebEngage s’est ouverte dans la même seconde où Blu a perdu le focus, d’après le propre journal de Blu. Lors du premier examen, dans les deux minutes suivant l’ouverture, elle ne s’est connectée qu’à WebEngage. Le contenu de ces connexions est chiffré et n’a pas été lu.

Ce qui a été lu dans le code, sans être vu en fonctionnement :

- la version de production nomme deux hôtes du domaine de la banque elle-même dont les noms les désignent comme un serveur de développement et un serveur de test ;
- elle contient un réglage pour Sentry, un service de rapports de plantage, qui pointe vers un hôte nommé comme serveur de développement ; aucune connexion vers lui n’a été vue ;
- le code, celui de Blu ou celui des bibliothèques qu’elle embarque, peut lire les identifiants de l’appareil, l’identifiant publicitaire, l’opérateur de la carte SIM, la localisation, les contacts, le presse-papiers et le nom du réseau Wi-Fi, et vérifie la présence du root, d’un VPN, d’un émulateur, d’outils de modification d’applis et de services d’accessibilité. C’est ce que le code peut faire, pas la preuve qu’il le fait.

Sur le téléphone de test, la caméra, le micro, la localisation, les contacts et le stockage n’étaient pas autorisés, si bien qu’Android aurait refusé toute lecture de la localisation ou des contacts pendant le test.

## Qui est concerné

Le constat porte sur la version 3.11.0.40 sur un téléphone sous Android 11. Le 19 décembre 2026, la boutique web de Google Play a répondu « introuvable » pour le paquet de l’appli dans les boutiques des trois pays vérifiés, et la fiche de l’appli sur Cafe Bazaar, une boutique Android, affichait la version 3.12.0.43, mise à jour le 14 décembre 2026. Cette version n’a pas été testée.

## Ce que l’on peut faire

La page des constats du projet suggère : avant d’ouvrir Blu, copiez quelque chose d’anodin pour qu’il ne reste rien de sensible dans le presse-papiers (certains claviers peuvent aussi le vider), et sous Android 12 et versions ultérieures, guettez le bref message qu’affiche Android quand une appli lit ce qu’une autre a copié ; laissez la caméra, la localisation et les contacts refusés sauf si une fonction que vous utilisez en a besoin ; réinitialisez ou supprimez l’identifiant publicitaire du téléphone dans les paramètres d’Android ; et installez l’appli depuis le canal propre de la banque et tenez-la à jour.

## Ce qui est contesté ou inconnu

La banque n’a pas été interrogée, comme le prévoit l’ADR 0064 pour le comportement propre d’une appli ; si elle répond, sa réponse sera citée sur la page des constats. Non vérifié : le trafic de l’appli après connexion au compte et ce que transportait chaque connexion ; les versions autres que 3.11.0.40 ; si le code qui lit les identifiants, la localisation ou les contacts est jamais appelé ; le certificat de signature de l’appli comparé à un certificat publié par la banque. Les constats reposent sur un téléphone, une version et une journée.

## Sources

- Datapavan, [Blu (bank app) 3.11.0.40: the clipboard, development hosts and marketing services](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md), 19 décembre 2026.
- Cafe Bazaar, [fiche de Blu](https://cafebazaar.ir/app/com.samanpr.blu), consultée le 21 décembre 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 décembre 2026.
