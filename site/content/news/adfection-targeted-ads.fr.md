---
title: "Le Parlement européen débat des logiciels espions diffusés par des publicités ciblées, après le rapport AdFection de Citizen Lab"
date: 2026-12-17
categories: ["spyware", "data"]
params:
  head: "Logiciels espions par la pub : débat au Parlement européen"
  source: "European Parliament"
  link: "https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today"
  source2: "Citizen Lab"
  link2: "https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/"
  what: "Citizen Lab a rapporté en octobre que Discover-Tech, une société publicitaire israélienne, exploitait une plateforme permettant à des fabricants de logiciels espions de choisir une personne par son identifiant publicitaire ou son adresse IP et d’infecter l’appareil dès l’affichage d’une publicité, sans aucun geste. Il a relié des attaques menées en 2024 et 2025 contre au moins 45 appareils d’Al Jazeera au logiciel espion de Candiru diffusé de cette manière. De mars à juin 2026, les publicités de la société portant son script d’attaque ont été affichées dans 75 373 applis Android et iOS et sur 120 768 sites web. Le 17 décembre, le Parlement européen a débattu des récentes révélations concernant la publicité numérique utilisée pour diffuser des logiciels espions zéro clic."
  why: "La plupart des personnes qui ont vu ces publicités n’étaient pas sélectionnées et n’ont reçu aucun code d’attaque, mais les publicités renvoyaient tout de même des données sur leur appareil à la société. Citizen Lab conseille de réinitialiser l’identifiant publicitaire du téléphone, de désactiver le suivi publicitaire et de bloquer les publicités."
  disputed: "Discover-Tech et Candiru n’ont pas répondu à Citizen Lab. Les publicités ont aussi atteint des réseaux de l’OTAN, des Nations unies et d’institutions de l’UE, mais selon Citizen Lab, une publicité affichée sur ces réseaux ne confirme pas à elle seule un ciblage ou une infection."
---

## Contexte

Quand une appli ou un site web affiche une publicité, celle-ci est généralement choisie lors d’une enchère en temps réel. Le code publicitaire de l’appli partage des informations sur l’utilisateur et l’appareil, comme les identifiants publicitaires, la localisation et l’adresse IP, pour que les acheteurs décident s’ils enchérissent. Citizen Lab explique que ce système est conçu pour permettre aux acheteurs de cibler une seule personne par son identifiant publicitaire mobile, un identifiant de cookie ou une adresse IP, et qu’une publicité peut contenir du code qui s’exécute dans l’appli ou le navigateur pendant son affichage.

## Ce qui s’est passé

Le 15 octobre 2026, Citizen Lab, à l’université de Toronto, a publié un rapport sur Discover-Tech, une entreprise basée en Israël qui se présente comme une société publicitaire. Citizen Lab a constaté que l’entreprise exploite une plateforme appelée Controlium qui permet à ses clients de choisir une personne par son identifiant publicitaire, son identifiant de navigateur ou son adresse IP, puis de profiler l’appareil ou de l’infecter automatiquement lorsqu’une publicité s’affiche. Citizen Lab appelle ce type d’attaque AdFection. Il présente le rapport comme la première confirmation technique publique d’une attaque par logiciel espion sans clic diffusée par des publicités ciblées.

Beaucoup de publicités de l’entreprise contenaient un script qui, à l’affichage de la publicité, contactait un serveur de Discover-Tech et envoyait les identifiants publicitaires de l’utilisateur. Le serveur décidait si cet appareil devait recevoir du code. Pour la plupart des spectateurs, il ne renvoyait rien.

En 2024 et 2025, au moins 45 appareils de la chaîne d’information Al Jazeera ont été visés par des attaques que Citizen Lab relie avec un haut degré de confiance au logiciel espion de Candiru diffusé par les publicités de Discover-Tech. Les journaux réseau d’Al Jazeera ont montré que chaque appareil infecté contactait d’abord les serveurs de Discover-Tech, puis un serveur de vérification de Candiru, puis un serveur de commande de Candiru. L’échantillon de logiciel espion récupéré sur l’un des appareils était un fichier Windows. Candiru s’est depuis rebaptisée Integrity Labs.

Citizen Lab a aussi analysé près de quatre milliards d’enregistrements d’enchères qu’un serveur de Discover-Tech laissait accessibles à tous. De mars à juin 2026, des publicités contenant le script d’attaque ont été montrées aux utilisateurs de 75 373 applis Android et iOS et aux visiteurs de 120 768 sites web. Citizen Lab a constaté que Discover-Tech figurait comme fournisseur agréé chez Google et chez l’organisation professionnelle IAB Europe, et que les deux l’ont retirée début octobre 2026 ; Google a aussi coupé son accès à ses plateformes d’échange publicitaire.

Le 17 décembre 2026, le Parlement européen a tenu un débat en plénière, avec le vice-président exécutif de la Commission Stéphane Séjourné, sur les « récentes révélations concernant l’utilisation de la publicité numérique comme arme pour des logiciels espions sans clic ». EU Perspectives a rapporté qu’il avait déclaré que ces informations, si elles étaient exactes, seraient très préoccupantes, mais qu’il revient aux autorités nationales d’enquêter.

## Qui est concerné

Les publicités ont été diffusées dans des applis Android et iOS de nombreux types, dont des lecteurs multimédias, une messagerie, des jeux, des applis de météo et de courriel, ainsi que sur des sites d’information et d’autres sites web dans de nombreux pays. Citizen Lab indique que les applis iOS ont affiché moins de ces publicités que les applis Android. Ses données montrent des publicités affichées sur les réseaux de l’OTAN, des Nations unies, du Parlement européen, de la Commission européenne et du Secrétariat général du Conseil de l’UE, ainsi que de ministères, de forces armées et d’opérateurs d’infrastructures de plusieurs pays.

## Ce que l’on peut faire

Citizen Lab énumère des mesures qui réduisent une partie de ce risque : réinitialiser régulièrement l’identifiant publicitaire du téléphone, désactiver le suivi publicitaire et utiliser les options de refus des applis ; utiliser une extension de blocage des publicités de confiance dans le navigateur et envisager un navigateur qui bloque le pistage ; et envisager un blocage des publicités pour tout le réseau, par exemple sur un routeur domestique. Il recommande l’aide d’experts à toute personne plus exposée en raison de qui elle est ou de ce qu’elle fait.

## Ce qui est contesté ou inconnu

Discover-Tech, Candiru (Integrity Labs) et plusieurs autres entreprises citées dans le rapport n’ont pas répondu aux demandes de commentaires de Citizen Lab dans le délai imparti. Citizen Lab précise qu’une publicité affichée sur un réseau sensible ne confirme pas à elle seule un ciblage ou une infection, et que ce qu’il a pu voir ne couvre qu’une des plateformes publicitaires de l’entreprise sur une période limitée. Le nombre de personnes réellement infectées n’est pas connu.

## Sources

- European Parliament, [EP Today](https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today), 17 décembre 2026.
- Citizen Lab, [Exposing AdFection: How Discover-Tech Turned Targeted Ads Into a Pipeline for Zero-Click Mercenary Spyware](https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/) (rapport 195), 15 octobre 2026.
- EU Perspectives, [Spyware adverts put Israel's EU data privileges under fire](https://euperspectives.eu/2026/12/european-lawmakers-demand-action-as-online-ads-becomes-a-weapon-for-spyware/), 18 décembre 2026.
