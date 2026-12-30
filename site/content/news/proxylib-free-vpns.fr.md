---
title: "Des applis VPN gratuites sur Google Play transformaient secrètement des téléphones en proxys"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  head: "VPN gratuits : des téléphones changés en proxys à votre insu"
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "Les chercheurs de HUMAN ont recensé 28 applis de Google Play, dont 17 VPN gratuits, qui transformaient des appareils Android en nœuds de proxy par une bibliothèque de code cachée, PROXYLIB, qu’un SDK appelé LumiApps peut aussi charger. Les applis ont été retirées de Google Play, et Malwarebytes dit que Play Protect protège désormais les utilisateurs contre PROXYLIB."
  why: "Un VPN gratuit peut utiliser votre connexion pour le trafic d’autres personnes, et les seuls signes peuvent être un Internet lent ou des sites bloqués."
  disputed: "Le lien avec le vendeur de proxys Asocks est la propre évaluation de HUMAN, et on ne sait pas bien ce que savaient les développeurs de ces applis."
---

## Contexte

Un réseau de proxys résidentiels vend l’usage des connexions internet de personnes ordinaires, pour que le trafic de ses clients semble venir d’adresses domestiques. Malwarebytes note que des criminels utilisent ces réseaux pour la fraude publicitaire, la pulvérisation de mots de passe (password spraying) et le bourrage d’identifiants (credential stuffing). The Hacker News ajoute que certains de ces réseaux sont construits en amenant les gens, par la ruse, à installer des applis qui font entrer leurs appareils dans le réseau.

## Ce qui s’est passé

L’équipe Satori de HUMAN, une entreprise de sécurité, a trouvé 28 applis sur Google Play contenant une bibliothèque de code cachée, qu’elle a nommée PROXYLIB, qui transformait les téléphones sur lesquels elles tournaient en nœuds de proxy. Malwarebytes rapporte que 17 des 28 étaient des VPN gratuits.

Les applis contactaient un serveur distant, enrôlaient le téléphone dans le réseau de proxys et traitaient les requêtes qui en venaient, à l’insu de l’utilisateur, rapporte The Hacker News.

HUMAN a aussi trouvé un SDK, LumiApps, qui permet de charger PROXYLIB. Les éditeurs d’applis pouvaient l’intégrer à leurs applis, et The Hacker News rapporte que LumiApps permettait aussi à n’importe qui d’envoyer le fichier d’installation d’une appli, même légitime, pour y faire ajouter le SDK. HUMAN a trouvé des centaines d’applis dans des dépôts d’applis tiers qui semblaient utiliser LumiApps, rapporte Malwarebytes. HUMAN a en outre relié PROXYLIB à Asocks, une entreprise qui vend l’accès à des nœuds de proxy, rapporte Malwarebytes.

Après les recherches de HUMAN, les 28 applis ont été retirées de Google Play. Malwarebytes dit que Google Play Protect, activé par défaut sur les appareils Android dotés des services Google Play, protège désormais automatiquement les utilisateurs contre PROXYLIB.

## Qui est concerné

Les utilisateurs d’Android qui ont installé l’une des 28 applis depuis Google Play, pour la plupart des VPN gratuits, ou l’une des applis modifiées contenant le SDK de LumiApps depuis des sites tiers.

## Ce que l’on peut faire

Malwarebytes conseille de désinstaller toute appli de la liste installée avant son retrait de Google Play, de ne pas installer d’applis depuis des sites web tiers et de ne pas installer de VPN gratuits. Il note que les personnes touchées pourraient remarquer une connexion internet lente, parce que d’autres utilisent leur bande passante, et que leur adresse IP pourrait à un moment être bloquée par des sites web.

## Ce qui est contesté ou inconnu

Le lien avec Asocks est une évaluation de HUMAN, qui a dit à Help Net Security y accorder un haut degré de confiance. Il a aussi noté que le site web d’Asocks ne donne aucune information sur la façon dont ses proxys résidentiels sont obtenus. On ne sait pas clairement ce que savait le développeur de chaque appli : selon HUMAN, un développeur pouvait utiliser LumiApps sans savoir ce qu’il faisait en arrière-plan. Les sources ne disent pas combien de téléphones ont été enrôlés, et The Hacker News compte 29 applis, et non 28.

## Sources

- Help Net Security, [Apps secretly turning devices into proxy network nodes removed from Google Play](https://www.helpnetsecurity.com/2024/03/26/smartphone-apps-proxy-network/), 26 mars 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1er avril 2024.
- The Hacker News, [Malicious Apps Caught Secretly Turning Android Phones into Proxies for Cybercriminals](https://thehackernews.com/2024/04/malicious-apps-caught-secretly-turning.html), 1er avril 2024.
