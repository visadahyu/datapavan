---
title: "Google retire des applis contenant un SDK de collecte de données, estimé présent sur 60 millions d’appareils"
date: 2022-04-06
categories: ["data"]
params:
  head: "Measurement Systems : Google retire des applis avec ce SDK"
  source: "SiliconANGLE (on the AppCensus findings)"
  link: "https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/"
  source2: "Bitdefender"
  link2: "https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies"
  what: "Des chercheurs d’AppCensus ont trouvé dans des applis de Google Play un SDK de la société panaméenne Measurement Systems, qui prenait numéros de téléphone, adresses e-mail et données GPS et pouvait lire le presse-papiers. Les applis qui le contenaient étaient estimées présentes sur au moins 60 millions d’appareils. Google en a retiré des dizaines en mars 2022."
  why: "Des applis ordinaires, dont des applis de prière et de radars routiers, contenaient ce code, et son fabricant payait les développeurs pour l’intégrer."
  disputed: "Des articles ont relié l’entreprise à un sous-traitant américain de la défense par des registres de sociétés et des enregistrements web. Measurement Systems a qualifié cela de faux et a nié tout lien de ce type."
---

## Contexte

De nombreuses applis intègrent des kits de développement logiciel (SDK), du code d’autres entreprises qui ajoute des fonctions ou rapporte de l’argent. Certains éditeurs de SDK paient les développeurs d’applis pour intégrer leur code, puis collectent des données auprès des utilisateurs de ces applis. Les utilisateurs ne peuvent généralement pas voir quels SDK une appli contient.

## Ce qui s’est passé

Serge Egelman, de l’International Computer Science Institute et de l’université de Californie à Berkeley, et Joel Reardon, de l’université de Calgary, qui dirigent la société d’analyse d’applis AppCensus, ont trouvé dans des applis Android de Google Play un SDK qui collectait les données des utilisateurs pour Measurement Systems S. de R.L., une société basée au Panama. Ils en ont informé Google, les autorités américaines de protection de la vie privée et le Wall Street Journal, qui a publié leurs constats le 6 avril 2022.

Selon le résumé des articles fait par SiliconANGLE, le SDK collectait des numéros de téléphone, des adresses e-mail, la position GPS et des identifiants du téléphone. Il pouvait aussi recueillir le contenu du presse-papiers, comme des mots de passe, lors d’un copier-coller, et parcourir certaines parties du stockage du téléphone, y compris les fichiers du dossier de téléchargements de WhatsApp. Bitdefender, citant AppCensus, ajoute les codes IMEI et les noms des réseaux Wi-Fi, et note que des applis différentes contenaient des implémentations différentes du SDK, si bien que les données variaient d’une appli à l’autre. Le Journal a rapporté que Measurement Systems payait des développeurs du monde entier pour intégrer le SDK, et leur disait vouloir en particulier des données du Moyen-Orient, d’Europe centrale et orientale et d’Asie.

Reardon a écrit qu’une base de données reliant les vraies adresses e-mail et les vrais numéros de téléphone des gens à l’historique précis de leurs déplacements pourrait servir à retrouver les déplacements d’une personne à partir de son numéro de téléphone ou de son adresse e-mail, et à cibler des journalistes, des dissidents ou des rivaux politiques.

Après le rapport des chercheurs, Google a retiré de Google Play les applis contenant le SDK le 25 mars 2022. Un porte-parole de Google a dit qu’elles pourraient revenir si le SDK était retiré.

## Qui est concerné

Les utilisateurs des applis Android qui contenaient le SDK. Parmi elles figuraient plusieurs applis de prière musulmane téléchargées plus de 10 millions de fois, une appli qui détecte les radars de vitesse sur les autoroutes et d’autres applis populaires ; Bitdefender écrit que les chercheurs ont identifié 11 applis, tandis que SiliconANGLE rapporte que Google en a retiré des dizaines. On estimait que les applis contenant le SDK étaient installées sur au moins 60 millions d’appareils Android.

## Ce que l’on peut faire

Les sources ne donnent pas de mesures précises. Bitdefender note que le retrait des applis de la boutique de Google n’arrête pas la collecte sur les téléphones où elles sont encore installées.

## Ce qui est contesté ou inconnu

Les articles ont relié Measurement Systems, par des registres d’entreprises et des enregistrements web, à un sous-traitant de la défense en Virginie qui fait du renseignement cyber, de la défense de réseaux et de l’interception de renseignement pour des agences de sécurité nationale américaines. AppCensus a constaté que le domaine de la société avait été enregistré par VOSTROM Holdings, une société de Virginie qui a aussi enregistré Packet Forensics, comme le cite Bitdefender. Measurement Systems a dit que ces accusations étaient fausses et qu’elle n’a aucun lien avec des sous-traitants de la défense américains. Le département de la Défense des États-Unis a dit, en réponse au rapport, qu’il achète des données publiques et disponibles dans le commerce pour étayer son analyse des menaces étrangères. Les sources n’établissent pas qui a reçu les données collectées.

## Sources

- SiliconANGLE, [Google removes Android apps with spyware linked to US security agencies](https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/), 6 avril 2022.
- Bitdefender, [Google Removes Spying Apps from Store; Data Possibly Collected by US Agencies](https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies), 8 avril 2022.
