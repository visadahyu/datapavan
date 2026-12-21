---
title: "Le SDK SpinOk, aux fonctions de logiciel espion, trouvé dans des applis totalisant 421 millions de téléchargements"
date: 2023-05-29
categories: ["data", "malware"]
params:
  source: "Doctor Web"
  link: "https://news.drweb.com/show/?i=14705"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/"
  what: "Doctor Web a trouvé dans 101 applis de Google Play un SDK marketing qui pouvait lister et envoyer des fichiers, et lire ou remplacer le contenu du presse-papiers. L’entreprise dit qu’une version ultérieure a abandonné ces fonctions. BleepingComputer rapporte que, parmi les dix applis listées les plus téléchargées, toutes sauf une ont été retirées."
  why: "Le code qu’un développeur ajoute pour la publicité peut atteindre vos fichiers et votre presse-papiers, et l’appli elle-même n’en montre aucun signe."
  disputed: "On ne sait pas bien si les éditeurs d’applis savaient ce que faisait le SDK. Le chiffre de 421 millions est un total pour toutes les applis, et certaines n’avaient le module que dans certaines versions."
---

## Contexte

Les développeurs d’applis ajoutent souvent à leurs applis des kits de développement logiciel (SDK) d’autres entreprises, pour des fonctions ou pour de l’argent. Ce code s’exécute avec le même accès que l’appli qui le contient, et l’utilisateur ne peut généralement pas le voir. SpinOk était proposé comme SDK marketing, censé entretenir l’intérêt des utilisateurs pour une appli avec des mini-jeux, des tâches et des prix et tirages au sort promis.

## Ce qui s’est passé

Le 29 mai 2023, l’éditeur d’antivirus Doctor Web a annoncé avoir trouvé des fonctions d’espionnage dans ce SDK, qu’il a nommé Android.Spy.SpinOk. Au démarrage, le module contacte son serveur en lui envoyant de nombreux détails techniques sur l’appareil, dont des données de capteurs qui peuvent l’aider à détecter un émulateur et à modifier son comportement pour échapper aux chercheurs ; pour la même raison, il ignore les réglages de proxy de l’appareil. Le serveur renvoie des adresses web que le module ouvre pour afficher des bannières publicitaires.

Le module donne aussi au code JavaScript de ces pages publicitaires des capacités supplémentaires : lister les fichiers de dossiers choisis, vérifier si un fichier ou un dossier existe, récupérer un fichier de l’appareil, et copier ou remplacer le contenu du presse-papiers. Doctor Web explique que cela permet aux opérateurs du module d’obtenir des informations et des fichiers confidentiels, par exemple des fichiers auxquels l’appli hôte a accès, en ajoutant le code adéquat à une page publicitaire.

Doctor Web a trouvé le module, et plusieurs variantes, dans 101 applis sur Google Play totalisant au moins 421 290 300 téléchargements, et en a informé Google. Parmi les plus téléchargées figuraient Noizz et Zapya, avec au moins 100 millions d’installations chacune, et VFly, MVBit et Biugo, avec au moins 50 millions chacune. Dans Zapya, le module n’était présent que de la version 6.3.3 à la 6.4, pas dans la version actuelle 6.4.1. SecurityWeek a rapporté que Google avait retiré certaines des applis.

Le 15 septembre 2023, Doctor Web a ajouté que SpinOk l’avait contacté pour revoir les fonctions à l’origine de la détection, et que SpinOk avait ensuite publié la version 2.4.2 du module, qui ne contient pas les fonctions d’espionnage.

## Qui est concerné

Les utilisateurs d’Android des applis de Google Play qui contenaient le module. Doctor Web dit que certaines le contenaient encore au moment de son rapport, que d’autres ne l’avaient que dans certaines versions, et que certaines avaient été retirées de Google Play. Sa liste complète des 101 applis est accessible depuis son rapport.

## Ce que l’on peut faire

Les sources ne donnent pas de mesures précises. La liste complète de Doctor Web montre quelles applis contenaient le module et, dans certains cas, quelles versions, comme Zapya de 6.3.3 à 6.4.

## Ce qui est contesté ou inconnu

Les sources ne disent pas si les développeurs des applis savaient ce que le SDK pouvait faire. Doctor Web décrit ce que le module pouvait faire, pas la fréquence à laquelle ses opérateurs ont utilisé ces fonctions ni ce qui a été pris. Le chiffre de 421 millions est le total des téléchargements des applis, et certaines applis ne contenaient le module que dans certaines versions, ce n’est donc pas un nombre de téléphones touchés. Doctor Web dit que la version 2.4.2 de SpinOk est exempte de ces fonctions.

## Sources

- Doctor Web, [Android apps containing SpinOk module with spyware features installed over 421,000,000 times](https://news.drweb.com/show/?i=14705), 29 mai 2023, mis à jour le 15 septembre 2023.
- BleepingComputer, [article sur les applis contenant SpinOk sur Google Play](https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/), mai 2023.
- SecurityWeek, [Spyware Found in Google Play Apps With Over 420 Million Downloads](https://www.securityweek.com/spyware-found-in-google-play-apps-with-over-420-million-downloads/), 31 mai 2023.
