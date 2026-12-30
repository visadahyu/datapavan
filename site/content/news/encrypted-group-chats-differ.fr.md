---
title: "Signal, WhatsApp : dans un groupe, tous ne voient pas forcément la même chose"
date: 2026-12-27
categories: ["flaws"]
params:
  head: "Signal, WhatsApp : en groupe, chacun peut voir autre chose"
  source: "Conférence au 40C3 (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co"
  source2: "Gegenhuber et al. (USENIX Security 2026)"
  link2: "https://arxiv.org/abs/2607.27510"
  what: "Dans les discussions de groupe de Signal, WhatsApp, iMessage et Threema, un membre qui utilise une appli modifiée peut montrer à d’autres membres des messages ou des résultats de sondage différents, et les applis n’en avertissent pas clairement. Des chercheurs d’Autriche l’ont décrit dans un article en juillet et l’ont montré de nouveau au congrès 40C3 à Hambourg le 27 décembre. Le chiffrement n’est pas cassé, et personne d’extérieur ne peut lire les messages par ce moyen. Les quatre éditeurs ont accusé réception des constatations. Selon la conférence, WhatsApp et Threema ont corrigé certains points dans leurs propres applis, mais personne n’a changé la conception à l’origine du problème."
  why: "Le chiffrement de bout en bout protège le contenu d’un message contre les personnes extérieures. Il ne promet pas que tout le monde dans un groupe reçoive le même message. On convient dans ces groupes de rendez-vous, de votes et de décisions, et chacun prend ce qu’il voit pour ce que voient tous les autres. Le danger ne vient pas seulement d’un membre malhonnête : quelqu’un qui a pris le contrôle de l’appareil d’un membre peut faire la même chose."
  disputed: "Éditeurs et chercheurs ne s’accordent pas sur le point de savoir si c’est une faille à corriger. Selon la conférence, Apple dit que cela fonctionne comme prévu, et Signal dit qu’il ne le corrigera pas pour l’instant, même si des changements sont possibles quand il refondra ses groupes. Aucune des sources ne fait état d’un groupe trompé de cette façon en dehors des tests et démonstrations des chercheurs eux-mêmes."
---

## Contexte

Signal, WhatsApp, iMessage et Threema chiffrent tous de bout en bout les discussions de groupe. Les spécialistes savent depuis 2009 qu’un tel chiffrement ne garantit pas à lui seul que tous les membres voient la même conversation, disent les chercheurs. Depuis, les groupes ont grandi et les sondages sont arrivés : iMessage et Signal, les derniers des quatre, les ont depuis 2025.

## Ce qui s’est passé

**L’article.** Les chercheurs, de l’IT:U, de l’université de Vienne et de SBA Research, ont signalé leurs constatations aux quatre éditeurs le 6 février 2026 et les ont publiées en juillet. Dans des groupes formés de leurs propres comptes, un membre doté d’une appli modifiée envoyait un message aux uns et un autre aux autres, ou laissait quelqu’un de côté. Les autres utilisaient les applis officielles, qui n’affichaient aucun avertissement clair.

**Les sondages.** Celui qui lance un sondage peut poser une question différente à certains membres ou, dans certaines des applis, intervertir l’ordre des réponses. Les votes comptent alors pour quelque chose que le votant ne voulait pas dire. Sur Threema, le créateur peut aussi envoyer un faux résultat en clôturant le sondage.

**La conférence.** Au 40C3, plus de 200 personnes du public ont rejoint un groupe de test sur Signal. Différents participants ont vu des contenus différents dans le même message, rapporte heise online.

**Les réponses des éditeurs en juillet,** telles que l’article les donne : Meta, propriétaire de WhatsApp, a versé une récompense de 1 000 dollars américains et prévoyait de corriger des points dans sa propre appli. Threema prévoyait la même chose, mais aucun changement de conception dans un avenir proche. Apple ne prévoyait pas de changement pour le moment. Signal a dit qu’une vue cohérente n’est pas aujourd’hui un objectif explicite de sa sécurité, mais que la refonte de ses discussions de groupe pourrait l’en rapprocher.

**En décembre,** dit la conférence, WhatsApp et Threema avaient corrigé certains points dans leurs propres applis et ne changeront pas la conception. Apple considère ce comportement comme voulu. La réponse de Signal est « won’t fix, yet », c’est-à-dire pas de correction pour l’instant ; les chercheurs sont toujours en contact avec lui.

**Travaux antérieurs.** La même équipe avait montré que quiconque connaît un numéro de téléphone peut envoyer des signaux silencieux à un utilisateur de Signal ou de WhatsApp. Cela révèle quand un téléphone est en ligne et combien d’appareils la personne utilise. Cela fonctionne toujours, selon la conférence et heise online. L’équipe avait aussi dénombré 3,5 milliards de comptes WhatsApp en essayant des numéros de téléphone ; WhatsApp a depuis limité ces requêtes.

## Qui est concerné

Les personnes qui participent à des discussions de groupe sur l’une des quatre messageries. L’attaquant doit être membre du groupe ou contrôler l’appareil d’un membre. Les chercheurs disent que cela compte surtout dans les grands groupes, que l’on rejoint souvent par un lien et où l’on ne peut pas faire confiance à tous les membres.

## Ce que l’on peut faire

Pas grand-chose : les sources ne mentionnent aucun réglage qui l’empêche. Reste la prudence.

- Pour un vote ou une décision qui compte, demander aux autres par un autre moyen, en personne ou lors d’un appel, ce qu’ils voient : la question, les réponses et le résultat.
- Ne pas prendre un sondage dans une discussion de groupe pour une preuve de ce que le groupe a décidé.
- L’approbation des autres sous un lien ne dit pas grand-chose. Dans l’exemple de l’article, ils réagissaient à un autre lien, inoffensif.

Les chercheurs ne déconseillent pas les messageries chiffrées. La présentation de la conférence dit que le chiffrement est une bonne chose, mais pas la fin de l’histoire.

## Ce qui est contesté ou inconnu

heise online rapporte les réponses des éditeurs un peu autrement : dans son article, WhatsApp et Signal ont corrigé des erreurs isolées, tandis qu’Apple et Threema ont seulement pris note des constatations. Le récit ci-dessus suit les mots des chercheurs eux-mêmes.

L’article propose des changements avec lesquels Signal et WhatsApp pourraient au moins avertir leurs utilisateurs. Selon la conférence, aucun n’a été adopté. Les sources ne disent pas si quelqu’un a utilisé la méthode contre un vrai groupe. Les chercheurs disent que des fichiers journaux peuvent contenir des traces, mais que peu de gens les consultent.

## Sources

- Aljosha Judmayer et Gabriel Gegenhuber, [End-to-End Encryption is not the End of the Story: Security and Privacy Issues in Signal, WhatsApp & Co.](https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co), conférence au 40C3, 27 décembre 2026.
- Gabriel K. Gegenhuber et d’autres, [Send and Pretend: Exploiting Transcript Consistency Issues in End-to-End Encrypted Group Chats](https://arxiv.org/abs/2607.27510), 29 juillet 2026, avec [le texte intégral](https://arxiv.org/html/2607.27510).
- USENIX Security 2026, [la page de l’article](https://www.usenix.org/conference/usenixsecurity26/presentation/gegenhuber), août 2026.
- heise online, [40C3: Why encrypted group chats offer a false sense of security](https://www.heise.de/en/news/40C3-Why-encrypted-group-chats-offer-a-false-sense-of-security-11572190.html), 28 décembre 2026.
