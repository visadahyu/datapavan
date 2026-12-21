---
title: "ESET découvre TZRat, un logiciel malveillant Android qui se fait passer pour Chrome et diffuse l’écran sans le consentement habituel"
date: 2026-12-01
categories: ["malware"]
params:
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET a trouvé TZRat, un logiciel malveillant qui se fait passer pour le navigateur Chrome, sur des téléphones en Roumanie et aux Émirats arabes unis en septembre et octobre 2026. Grâce au service d’accessibilité, il active « Options pour les développeurs » et « Débogage sans fil », lit le code d’association à l’écran et associe le téléphone à lui-même. Il peut ensuite exécuter des commandes en tant que shell système et diffuser l’écran avec l’outil scrcpy, sans demande de capture d’écran ni icône, et il enregistre les frappes au clavier ainsi que le code PIN ou le schéma de verrouillage."
  why: "Une fois l’association faite, aucune autre demande d’autorisation n’apparaît. Si l’association réussit, un appareil nommé tz-admin@android s’affiche dans les réglages « Débogage sans fil » du téléphone."
  disputed: "On ignore comment TZRat arrive sur les téléphones. ESET n’en a trouvé aucune trace sur Google Play et l’attribue avec une confiance moyenne à un groupe sinophone ; le nom Tianze Technology présent dans son code est celui d’une vraie entreprise, peut-être usurpé. Des panneaux de contrôle de TZRat et du kit d’exploits iOS DarkSword ont été hébergés à la même adresse IP, mais ESET dit n’avoir trouvé aucune preuve solide d’un lien entre les deux."
---
