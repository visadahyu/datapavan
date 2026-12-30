---
title: "On a trouvé des logiciels malveillants Android signés avec des clés de plateforme de fabricants de téléphones"
date: 2022-12-01
categories: ["malware", "flaws"]
params:
  head: "Malwares Android signés avec des clés de fabricants"
  source: "BleepingComputer (on Google's Android partner report)"
  link: "https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/"
  source2: "The Register"
  link2: "https://www.theregister.com/2022/12/05/compromised_android_keys/"
  what: "L’équipe de sécurité Android de Google a recensé dix échantillons de logiciels malveillants signés avec des clés de plateforme ayant fuité, les clés qui peuvent donner à une appli un accès au niveau du système. Des clés de Samsung, LG, Revoview et MediaTek figuraient parmi celles identifiées ; les propriétaires de certaines autres ne l’ont pas été."
  why: "Une appli signée avec une telle clé peut demander les mêmes privilèges que le système, avec un large accès aux données du téléphone."
  disputed: "Google a dit que les fabricants de téléphones avaient agi pour protéger les utilisateurs et qu’il n’avait vu aucun signe de ces logiciels malveillants sur Google Play. Des articles de l’époque disaient que certaines des clés ayant fuité servaient encore à signer des applis."
---

## Contexte

Chaque fabricant de téléphones Android signe le cœur de son système avec une clé qui lui est propre, son certificat de plateforme. L’alerte de Google explique que ce certificat signe l’application « android » de l’image système, qui s’exécute avec un identifiant d’utilisateur très privilégié, android.uid.system, et détient des autorisations système, dont des autorisations d’accès aux données de l’utilisateur. Toute autre appli signée avec le même certificat peut demander à s’exécuter avec ce même identifiant et obtenir ainsi le même niveau d’accès. BleepingComputer ajoute que ces privilèges comprennent la gestion des appels en cours, l’installation ou la suppression d’applis et la collecte d’informations sur l’appareil.

## Ce qui s’est passé

Łukasz Siewierski, rétro-ingénieur dans l’équipe de sécurité Android de Google, a trouvé des logiciels malveillants signés avec les certificats de plateforme de plusieurs fabricants d’appareils Android. Son rapport, déposé dans l’outil de suivi des problèmes de l’Android Partner Vulnerability Initiative et rendu public au plus tard le 1er décembre 2022, listait dix échantillons de logiciels malveillants avec leurs empreintes SHA-256 et les certificats utilisés pour les signer.

En cherchant ces empreintes sur VirusTotal, BleepingComputer a constaté que certains certificats appartenaient à Samsung Electronics, LG Electronics, Revoview et MediaTek. Les propriétaires des autres n’ont pas pu être déterminés. Les sociétés de sécurité présentes sur VirusTotal ont détecté les échantillons comme des chevaux de Troie affichant des publicités, des voleurs d’informations, Metasploit et des droppers, capables d’installer d’autres logiciels malveillants. BleepingComputer a publié les noms de paquet des dix échantillons.

Le rapport de Google demandait à chaque fabricant concerné de remplacer le certificat par un nouveau jeu de clés, d’enquêter sur la façon dont il avait fuité, et de signer le moins d’applis possible avec le certificat de plateforme, afin qu’un remplacement coûte moins cher si cela se reproduisait.

## Qui est concerné

Le rapport concerne les appareils Android dont les certificats de plateforme des fabricants figuraient parmi les dix. Les sources ne disent pas quels modèles d’appareils, combien de téléphones ni où les échantillons ont été trouvés : dans une boutique d’applis, sur des sites tiers ou lors d’attaques ciblées. Google a dit aux deux médias qu’aucun signe n’indiquait que le logiciel malveillant était ou avait été sur Google Play.

## Ce que l’on peut faire

Google a conseillé aux utilisateurs de s’assurer qu’ils utilisent la dernière version d’Android. L’entreprise a dit que les fabricants de téléphones avaient mis en place des protections pour leurs utilisateurs, que sa Build Test Suite, qui analyse les images système, détecte les clés compromises, et que Google Play Protect détecte le logiciel malveillant. Mishaal Rahman, cité par The Register, a averti qu’on ne peut pas être sûr qu’une appli vient du vrai fabricant si le certificat de plateforme de ce fabricant a fuité, et a déconseillé d’installer de telles applis depuis des sites tiers, en dehors de Google Play ou de la boutique de confiance du fabricant lui-même.

## Ce qui est contesté ou inconnu

On ne sait pas comment ces certificats en sont venus à signer des logiciels malveillants : BleepingComputer a écrit qu’aucune information ne permettait de savoir si des attaquants les avaient volés ou si une personne disposant d’un accès autorisé avait signé les applis. Google a dit que toutes les parties concernées avaient été informées et avaient pris des mesures pour limiter l’impact sur les utilisateurs. BleepingComputer a toutefois constaté qu’au moins le certificat de Samsung ayant fuité servait encore à signer des applis, et The Register a rapporté qu’au 1er décembre certains des certificats ayant fuité étaient encore utilisés pour signer.

## Sources

- BleepingComputer, [Samsung, LG, Mediatek certificates compromised to sign Android malware](https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/), 1er décembre 2022.
- The Register, [Google warns stolen Android keys used to sign info-stealing malware](https://www.theregister.com/2022/12/05/compromised_android_keys/), 5 décembre 2022.
