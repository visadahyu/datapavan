---
title: "Le piratage de Gravy Analytics montre comment les données de position des applis arrivent chez les courtiers"
date: 2025-01-07
categories: ["data"]
params:
  source: "404 Media"
  link: "https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/"
  source2: "The Register"
  link2: "https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/"
  what: "Des pirates ont affirmé avoir volé des listes de clients et des données de position de smartphones au courtier Gravy Analytics, qui a ensuite confirmé une violation de données. Une plainte dit que les coordonnées provenaient d’applis, dont Tinder, Grindr et Candy Crush."
  why: "Les données de position d’applis du quotidien peuvent finir chez des entreprises dont l’utilisateur n’a jamais entendu parler, puis chez des pirates."
  disputed: "La taille de 17 To est une affirmation du pirate, et la liste d’applis vient d’une plainte."
---

## Contexte

Gravy Analytics est un courtier américain en données de localisation ; sa filiale Venntel a vendu des données de localisation de smartphones au gouvernement américain, rapporte 404 Media. En 2023, elle a fusionné avec Unacast, une entreprise fondée en Norvège. TechCrunch rapporte que Gravy affirme suivre plus d’un milliard d’appareils par jour et tire une grande partie de ses données des enchères en temps réel, ces enchères d’une fraction de seconde qui décident de la publicité affichée par un téléphone, lors desquelles les enchérisseurs peuvent voir des informations sur l’appareil, son adresse IP et parfois sa position précise.

## Ce qui s’est passé

Le 7 janvier 2025, 404 Media a rapporté que des pirates affirmaient s’être introduits chez Gravy Analytics et avoir volé des listes de clients, des informations sur l’ensemble du secteur et des données de localisation de smartphones montrant les déplacements précis de personnes, et qu’ils menaçaient de les publier. The Register rapporte qu’un criminel a publié des captures d’écran sur XSS, un forum russophone de cybercriminalité, affirmant que 17 To d’enregistrements avaient été dérobés dans le stockage cloud Amazon de l’entreprise.

Dans une notification à l’autorité norvégienne de protection des données, Unacast, la société mère de Gravy, a dit avoir constaté le 4 janvier 2025 qu’un pirate avait obtenu des fichiers de son environnement cloud Amazon au moyen d’une « clé détournée », rapporte TechCrunch. Elle a aussi prévenu l’autorité britannique de protection des données, l’Information Commissioner’s Office, qui a dit avoir reçu un signalement de Gravy Analytics et mener des vérifications.

TechCrunch a rapporté que le pirate a publié un échantillon de plus de 30 millions de points de localisation, selon Baptiste Robert, de Predicta Lab, qui l’a obtenu. Il incluait des appareils à la Maison-Blanche, au Kremlin, dans la Cité du Vatican et sur des bases militaires, et permettait de suivre une personne ordinaire de New York jusqu’à son domicile dans le Tennessee. The Register a rapporté le 6 février 2025 qu’une nouvelle plainte déposée dans le nord de la Californie, au moins la quatrième contre Gravy depuis janvier, affirme que les données volées contenaient des dizaines de millions de coordonnées de téléphones aux États-Unis, en Russie et en Europe, obtenues via des applis comme Tinder, Grindr, Candy Crush, Subway Surfers, Moovit, MyFitnessPal et de nombreuses applis de VPN.

## Qui est concerné

Les personnes dont les applis de téléphone ont affiché des publicités ou partagé leur localisation dans le système publicitaire, sous Android et sur iPhone, dans de nombreux pays. TechCrunch note que des applis citées dans l’échantillon, dont FlightRadar, Grindr et Tinder, ont nié toute relation commerciale directe avec Gravy mais ont reconnu afficher des publicités ; du fait du fonctionnement du système publicitaire, les données des utilisateurs d’une appli peuvent être collectées sans que l’appli le sache ou y consente.

## Ce que l’on peut faire

TechCrunch, citant l’Electronic Frontier Foundation, suggère un bloqueur de publicités ou de contenu sur le téléphone. Sous Android, il conseille d’aller dans Confidentialité puis Annonces dans les paramètres du téléphone et de supprimer l’identifiant publicitaire si l’option existe, ou sinon de le réinitialiser régulièrement ; sur iPhone, de désactiver les demandes de suivi des applis. Il ajoute que refuser la localisation précise aux applis qui n’en ont pas besoin réduit la quantité de données existantes.

## Ce qui est contesté ou inconnu

La taille de 17 To est une affirmation du pirate. La liste des applis provient des allégations d’une plainte, non d’une décision de justice. 404 Media a constaté, rapporte TechCrunch, qu’une grande partie des données de localisation avait été déduite des adresses IP des propriétaires des appareils plutôt que tirée du GPS d’un téléphone. Gravy-Unacast n’a pas répondu à The Register.

## Sources

- 404 Media, [Hackers Claim Massive Breach of Location Data Giant, Threaten to Leak Data](https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/), 7 janvier 2025 (seul le début est en accès libre).
- The Register, [Coordinates of millions of smartphones feared stolen, sparking yet another lawsuit against data broker](https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/), 6 février 2025.
- TechCrunch, [A breach of Gravy Analytics' huge trove of location data threatens the privacy of millions](https://techcrunch.com/2025/01/13/gravy-analytics-data-broker-breach-trove-of-location-data-threatens-privacy-millions/), 13 janvier 2025.
