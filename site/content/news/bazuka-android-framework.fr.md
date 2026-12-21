---
title: "ThreatFabric décrit Bazuka, un logiciel malveillant Android qui se cache derrière une image de l’écran d’accueil"
date: 2026-11-18
categories: ["malware"]
params:
  source: "ThreatFabric"
  link: "https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html"
  what: "ThreatFabric a trouvé Bazuka fin octobre en enquêtant sur une appli de relais de cartes bancaires : un dropper, un noyau et 23 modules qui enregistrent les frappes au clavier, capturent le code PIN ou le schéma de verrouillage, lisent les SMS et les codes à usage unique, remplacent les adresses de portefeuilles de cryptomonnaies dans le presse-papiers et relaient les données de cartes sans contact. Grâce au service d’accessibilité, il désactive le composant de protection de Google Play et active « Débogage sans fil » pour s’octroyer davantage d’accès. Il peut masquer ce qu’il fait derrière une capture de l’écran d’accueil ou de verrouillage."
  why: "La victime installe d’abord une appli depuis une page de téléchargement, attirée par exemple par des contenus pour adultes ; une fois le service d’accessibilité obtenu, le logiciel malveillant s’accorde lui-même ses autorisations."
  disputed: "ThreatFabric ne nomme ni banque ni pays visés et ne donne aucun nombre de victimes. Des réglages de son générateur de droppers visent à aider l’appli à passer l’examen de Google Play, ce que ThreatFabric lit comme l’intention de ses auteurs d’utiliser Google Play, mais elle n’a vu aucun signe que cela se soit produit."
---
