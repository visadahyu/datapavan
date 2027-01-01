---
title: "Claude a envoyé des titres de discussions et la position de certains téléphones à une société antifraude, dit Anthropic"
date: 2027-01-01
categories: ["data"]
params:
  head: "Claude : titres de discussions, parfois la position, à Sift"
  source: "Anthropic"
  link: "https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html"
  what: "Anthropic, qui conçoit l’assistant d’IA Claude, dit avoir envoyé involontairement les titres de discussions, de projets et d’artefacts à Sift, une société à laquelle elle fait appel pour détecter les faux comptes et la fraude. Dans des cas qu’elle qualifie de limités, Sift a pu recueillir aussi la position d’un téléphone, quand la personne y avait donné accès à l’appli mobile Claude. Les titres sont partis des versions web et ordinateur, à différents moments entre juin 2024 et décembre 2026. Anthropic dit que les conversations complètes n’ont pas été partagées et que Sift travaille avec elle à supprimer les données. Quelques jours plus tôt, elle avait mis fin à un contrôle caché de l’appareil dans son appli pour ordinateur, et dit que ses applis pour téléphone contenaient du code pour un contrôle semblable."
  why: "Le titre d’une discussion en est le plus souvent un court résumé, et il peut reprendre mot pour mot ce que la personne a écrit. Sur un téléphone, c’est la position qui compte : l’accès accordé à une appli peut aussi servir à une autre société dont le code y est intégré. Anthropic dit que sont concernées des versions de l’appli publiées entre septembre 2025 et juillet 2026, et demande aux utilisateurs d’iOS et d’Android d’avoir la version 1.260709 ou ultérieure."
  disputed: "Que ce soit involontaire, qu’aucune conversation complète n’ait été envoyée et que les données soient en cours de suppression, seule Anthropic l’affirme. Elle ne dit pas combien de personnes sont concernées ni quelle était la précision de la position. À propos du contrôle de l’appareil, des critiques l’accusent de minimiser ce que son code pouvait faire. Le chercheur en sécurité Patrick Wardle, qui a examiné la version Mac, ne parlerait pas, pour ce contrôle, de logiciel espion « au sens traditionnel », d’après ce qu’il a pu vérifier sur macOS, et juge plausible l’explication d’Anthropic."
---

## Contexte

Anthropic dit avoir constaté une hausse des faux comptes ouverts en masse et revendus, y compris à des personnes qu’elle a exclues. Pour les détecter, elle fait appel à Sift, une société extérieure. Les artefacts sont des documents et de petites applications que Claude crée dans une discussion.

## Ce qui s’est passé

Le 27 décembre, un développeur qui utilise le nom WildVariable01 a décrit un module caché dans Claude Desktop, qui examinait l’ordinateur. Anthropic a confirmé ce contrôle et y a mis fin. D’autres ont ensuite cherché plus loin et trouvé le code de Sift dans les versions ordinateur et web. Plus tard, Anthropic a publié une page sur ce qu’elle avait envoyé à Sift.

**Sur les téléphones :**

- Position. Si la personne y avait donné accès à l’appli Claude, Sift a pu recueillir la position de l’appareil.
- Contrôle de l’appareil. Anthropic dit que ses applis iOS et Android contenaient du code « lié à un test semblable ». Il est désactivé, les données recueillies sont en cours de suppression, et de prochaines mises à jour retireront le code.

**Sur le web et l’ordinateur :**

- Titres de discussions, de projets et d’artefacts.
- Adresses de pages. Si quelqu’un a ouvert Claude par un lien où une question était déjà inscrite, l’adresse a pu contenir cette question.
- Contrôle de l’appareil. Il a eu lieu dans l’appli pour ordinateur du 15 au 27 décembre, sur moins de 10 % des comptes Free, Pro, Max et Ultra, dit Anthropic. Il recueillait des détails sur le matériel, le système et le réseau, l’usage éventuel d’un VPN ou d’un proxy, et des identifiants de l’appareil. Selon Anthropic, ceux-ci étaient hachés, c’est-à-dire transformés en un code brouillé, sur l’ordinateur avant l’envoi, sauf une clé créée par l’appli elle-même, hachée avant d’être stockée. Anthropic dit que le test n’a lu ni discussions ni documents.

Le chercheur Lukasz Olejnik dit que le code de Sift, dans l’appli pour ordinateur et sur le site, envoie l’identifiant du compte et près de 80 renseignements sur l’appareil. Il est chargé depuis une adresse d’Anthropic, dit-il, si bien que les bloqueurs peuvent ne pas voir que les données vont à une autre société.

The Hacker News signale aussi un second contrôle, conçu pour recueillir 23 renseignements sur le navigateur et l’appareil. Il a depuis été retiré de Claude Desktop.

## Qui est concerné

Pour la position : les personnes qui y avaient donné accès à l’appli Claude sur iOS ou Android, dans des versions publiées entre septembre 2025 et juillet 2026. Pour les titres : les utilisateurs de Claude sur le web et dans l’appli pour ordinateur, quel que soit leur abonnement (de juin 2024 à décembre 2026) ; de Claude Code sur le web (de janvier à mai 2026) et dans l’appli pour ordinateur (de janvier à décembre 2026) ; et de Claude Duet sur le web et dans l’appli pour ordinateur (de septembre à décembre 2026). La liste d’Anthropic ne cite ici aucune appli pour téléphone. Elle exclut, entre autres, l’API et Claude Code dans le terminal.

## Ce que l’on peut faire

- Sur un téléphone, mettre Claude à jour vers la version 1.260709 ou ultérieure, puis installer la prochaine mise à jour, qui retire le code du contrôle de l’appareil.
- Regarder dans les réglages du téléphone si Claude a accès à la position, et le lui retirer si ce n’est pas utile. Anthropic dit que l’accès de l’appli mobile se gère à cet endroit.
- Sur le web, recharger les onglets ouverts. Sur un ordinateur, mettre à jour et redémarrer Claude Desktop.

Pour le contrôle de l’appareil, Anthropic dit que personne n’a rien à faire pour que les données soient supprimées, et qu’elle ne conserve que ce que la loi exige.

## Ce qui est contesté ou inconnu

Anthropic ne dit pas ce que le contrôle a recueilli dans les applis pour téléphone, ni quand, ni auprès de combien de personnes. Les analyses extérieures lues pour cet article portent sur les versions ordinateur et web. Anthropic dit chercher encore ce qui est parvenu à Sift et vérifier ce qu’elle partage avec d’autres sociétés. Elle dit aussi que Sift lui a assuré ne pas utiliser les titres pour entraîner ses modèles. Aucune des sources ne comporte de déclaration de Sift.

Anthropic dit elle-même que le code du contrôle de l’appareil était « plus large que ce que le test exigeait » et aurait pu accéder à des données qu’elle n’a pas recueillies. Dans un test hors ligne de la version Windows, WildVariable01 a compté 153 requêtes au système. CyberInsider écrit qu’elles portaient aussi sur les noms d’utilisateur locaux et sur le décompte de l’activité du clavier et de la souris.

Le cryptographe Nadim Kobeissi accuse Anthropic de minimiser sa responsabilité, et le chercheur en IA Delip Rao dit qu’elle est devenue « une société de surveillance de masse ». Anthropic dit que son but était d’arrêter les faux comptes créés en masse, et qu’elle cherchera des moyens d’être plus transparente sur de tels tests.

Datapavan est développé avec l’aide de Claude, et la première version de cet article a elle aussi été rédigée avec son aide.

## Sources

- Anthropic, [Chat titles and location data erroneously shared with our fraud prevention provider](https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider), dernière modification le 1er janvier 2027.
- The Hacker News, [Anthropic Removes Hidden Claude Desktop Fingerprinting Module, Disables Similar Android and iOS Code](https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html), 29 décembre 2026, mis à jour depuis.
- Anthropic, [Removing a fraud prevention test from Claude](https://support.claude.com/en/articles/19289096-removing-a-fraud-prevention-test-from-claude), dernière modification le 29 décembre 2026.
- CyberInsider, [Anthropic rolls back Claude fingerprinting, pledges to delete user data](https://cyberinsider.com/anthropic-removes-claude-desktop-device-fingerprinting/), 29 décembre 2026.
- Anthropic, [Does Claude use my location?](https://privacy.claude.com/en/articles/11186740-does-claude-use-my-location), lu le 1er janvier 2027.
