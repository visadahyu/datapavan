---
title: "Le logiciel espion LANDFALL a visé des téléphones Samsung Galaxy par une faille dans le traitement des images"
date: 2025-11-07
categories: ["spyware", "flaws"]
params:
  head: "LANDFALL : logiciel espion visant des Samsung Galaxy"
  source: "Unit 42, Palo Alto Networks"
  link: "https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/"
  source2: "TechCrunch"
  link2: "https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/"
  what: "Unit 42, de Palo Alto Networks, a trouvé un logiciel espion Android envoyé dans des fichiers image malformés qui utilisaient une faille de Samsung, corrigée en avril 2025. Les échantillons datent de juillet 2024. Son code pointe vers l’enregistrement et le vol de la position, de photos et de messages. L’envoi n’a peut-être nécessité aucun appui sur l’écran ; ce n’est pas confirmé."
  why: "La faille se trouvait dans la propre bibliothèque d’images de Samsung, et le correctif n’a atteint les téléphones que par une mise à jour de sécurité."
  disputed: "Unit 42 ne l’a attribué à aucun fournisseur ni gouvernement. Le développeur et le nombre de victimes sont inconnus."
---

## Contexte

Les téléphones décodent automatiquement les images, par exemple pour afficher un aperçu dans une conversation, si bien qu’une faille dans une bibliothèque d’images peut permettre à une image piégée d’exécuter du code. En août 2025, Apple a corrigé CVE-2025-43300, une faille dans son traitement des images DNG, un format de photo brute, que des attaquants auraient exploitée ; une chaîne d’exploits touchant des appareils Apple et WhatsApp a attiré l’attention ce mois-là. En cherchant des échantillons de cet exploit iOS, des chercheurs de l’Unit 42 de Palo Alto Networks ont trouvé autre chose.

## Ce qui s’est passé

Le 7 novembre 2025, Unit 42 a publié son analyse de LANDFALL, un logiciel espion Android conçu pour les téléphones Samsung Galaxy. Il était caché dans des fichiers image DNG malformés qui exploitaient CVE-2025-21042, une faille de la bibliothèque de traitement d’images de Samsung. Les fichiers avaient été envoyés sur VirusTotal, un service d’analyse de logiciels malveillants, au cours de 2024 et début 2025 ; les plus anciens datent de juillet 2024. Leurs noms, comme « WhatsApp Image 2025-02-10 at 4.54.17 PM.jpeg », laissent penser qu’ils ont été envoyés par WhatsApp. Unit 42 n’a trouvé aucune faille inconnue dans WhatsApp lui-même.

La faille a été exploitée dans la nature avant que Samsung ne la corrige en avril 2025, à la suite de signalements d’attaques. En septembre 2025, Samsung a corrigé une seconde faille dans la même bibliothèque, CVE-2025-21043. Unit 42 qualifie LANDFALL de logiciel de niveau commercial. La partie qu’elle a analysée, un chargeur, peut recueillir des informations sur l’appareil et la carte SIM et charger d’autres composants ; son code indique l’enregistrement du micro et des appels, le suivi de la localisation et la récupération des photos, des contacts, de l’historique des appels, des messages, des fichiers et de l’historique de navigation. Unit 42 n’a pas obtenu les étapes ultérieures, ces capacités ont donc été lues dans le code, et pas toutes observées en fonctionnement.

## Qui est concerné

Les téléphones Samsung Galaxy. Le code du logiciel espion nomme les séries Galaxy S22, S23 et S24, le Z Fold4 et le Z Flip4. Itay Cohen, d’Unit 42, a dit à TechCrunch que la faille était peut-être aussi présente sur d’autres modèles Galaxy et touchait Android 13 à 15. Les données de VirusTotal indiquent des cibles possibles en Irak, en Iran, en Turquie et au Maroc ; le CERT national turc, USOM, a classé comme malveillantes des adresses IP des serveurs de LANDFALL. Unit 42 décrit une activité ciblée au Moyen-Orient, et Cohen a parlé d’une attaque de précision contre des personnes précises, et non d’un logiciel malveillant diffusé en masse.

## Ce que l’on peut faire

Unit 42 dit que la faille est corrigée depuis avril 2025, si bien qu’il n’y a pas de risque persistant pour les utilisateurs actuels de Samsung, et que le correctif de septembre 2025 ajoute une protection contre ce type d’attaque.

## Ce qui est contesté ou inconnu

Unit 42 n’a pas pu attribuer LANDFALL à un fournisseur de logiciels espions ou à un gouvernement connus. Elle note que ses serveurs et ses schémas de domaines ressemblent à ceux de Stealth Falcon, un groupe déjà observé en train de cibler des personnes au Moyen-Orient, et que le logiciel espion se nomme lui-même « Bridge Head », un nom que plusieurs entreprises de logiciels espions utilisent pour leurs chargeurs, mais dit que ni l’un ni l’autre n’est un lien direct. Il n’est pas confirmé que la diffusion ne nécessitait aucun toucher de la victime : Unit 42 dit qu’elle impliquait peut-être une diffusion sans clic. On ne sait pas qui a développé le logiciel espion ni combien de personnes ont été ciblées. Samsung n’a pas répondu à TechCrunch.

## Sources

- Unit 42, Palo Alto Networks, [LANDFALL: New Commercial-Grade Android Spyware in Exploit Chain Targeting Samsung Devices](https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/), 7 novembre 2025.
- TechCrunch, ['Landfall' spyware abused zero-day to hack Samsung Galaxy phones](https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/), 7 novembre 2025.
