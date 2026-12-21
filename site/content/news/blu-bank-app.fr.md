---
title: "Laboratoire de Datapavan : l’appli bancaire Blu a lu le presse-papiers à son ouverture et contacté deux services marketing"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "Sur le téléphone du projet, sous Android 11, la version 3.11.0.40 de Blu, l’appli de la banque numérique de Bank Saman, a lu le presse-papiers à son ouverture ; Android 11 n’affiche aucun avertissement dans ce cas. Pendant son utilisation, elle s’est connectée à WebEngage, un service d’analyse marketing, et à AdTrace, un service d’attribution des installations, en plus du serveur de la banque. Sa version publiée contient aussi des serveurs de développement et de test et un réglage de rapports de plantage qui pointe vers un serveur de développement, et son code peut lire les identifiants de l’appareil, la position et les contacts, et vérifie la présence du root, d’un VPN, d’un émulateur et de services d’accessibilité. Ces derniers points ont été lus dans son code, pas observés en fonctionnement."
  why: "Elle peut lire tout ce qui a été copié avant son ouverture, comme un mot de passe ou un code à usage unique, et Android 11 et les versions antérieures ne le signalent pas. Vider le presse-papiers avant de l’ouvrir et garder la position et les contacts refusés limitent ce qu’elle peut obtenir ; réinitialiser l’identifiant publicitaire limite ce que les services de publicité et de marketing peuvent relier d’une appli à l’autre."
  disputed: "La banque n’a pas été interrogée, comme le prévoit la règle publiée de Datapavan pour le comportement propre d’une appli. Le test porte sur une version, sur un téléphone, le 12 novembre 2026 ; la version actuelle, la 3.12.0.43, n’a pas été testée."
---
