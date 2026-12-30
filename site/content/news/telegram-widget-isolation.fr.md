---
title: "Telegram isole les widgets de messages des bots sur Android après une faille signalée, que son dirigeant dément"
date: 2026-11-12
categories: ["flaws"]
params:
  head: "Telegram isole les widgets de bots après une faille signalée"
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Les nouveaux widgets de Telegram permettent aux bots d’envoyer de petits programmes qui s’exécutent dans une discussion, sur l’appareil de l’utilisateur. Deux jours après que les bots ont pu en envoyer, un compte nommé V12 a publié une vidéo affirmant que n’importe quel message pouvait désormais exécuter du code. Le code source publié par Telegram pour Android 13.2.2 a ensuite placé le moteur des widgets dans un processus isolé qui lui est propre, avec un filtre d’appels système. Une société de sécurité, NebuSec, dit avoir fait passer du code au-delà de ce filtre de deux façons, démontrées sur un serveur de test."
  why: "Le code du widget d’un bot s’exécute sur le téléphone lui-même : sa sécurité repose donc sur le bac à sable de Telegram. Pour l’instant, seuls des bots approuvés peuvent envoyer des widgets sur le service réel."
  disputed: "Pavel Durov, dirigeant de Telegram, a écrit que le problème n’existe pas, que personne ne pouvait être piraté simplement en recevant un message puisqu’il fallait d’abord lancer un service tiers, et que même cela était entièrement corrigé côté serveur ; son message est antérieur à l’annonce de NebuSec. NebuSec retient pour l’instant les détails des bogues et ne dit pas ce que le code pouvait atteindre. Dans le code source publié de la version 13.2.2, le filtre bloque les nouveaux processus mais se contente d’enregistrer les autres appels listés, a constaté The Hacker News."
---

## Contexte

En novembre 2026, Telegram a introduit les widgets : de petits blocs interactifs que les bots envoient dans les messages de discussion. La documentation de Telegram indique que le JavaScript d’un widget s’exécute sur l’appareil de l’utilisateur dans QuickJS, un petit moteur JavaScript, jamais dans un navigateur, dans un bac à sable sans accès au réseau, et que dans le service de production les widgets ne fonctionnent pour l’instant que dans la discussion privée avec le bot ; le reste fonctionne sur le serveur de test de Telegram.

## Ce qui s’est passé

Les bots ont pu commencer à envoyer des widgets dans la semaine précédant le 17 novembre, rapporte The Hacker News. Deux jours plus tard, un compte nommé V12 a publié une vidéo sur X affirmant que n’importe quel message Telegram pouvait désormais servir à exécuter du code à distance. Telegram a dit que le problème de cette première démonstration avait été corrigé et que le correctif avait atteint tous les utilisateurs.

Le 12 novembre 2026, Telegram a publié le code source de Telegram for Android 13.2.2 (7303). On y voit que le moteur des widgets s’exécute comme un service distinct dans un processus isolé ; un commentaire dans le manifeste de l’appli indique « aucune autorisation, aucun fichier ni réseau ; un processus par widget ». Le moteur a aussi reçu un filtre seccomp, qui peut bloquer ou enregistrer les appels système du processus.

Le 13 novembre, Pavel Durov, directeur général de Telegram, a publié un message sur la « prétendue RCE dans les nouveaux widgets de TG pour Android/Windows » : « Le problème n’existe pas. Personne ne pouvait être piraté simplement en recevant un message. Il fallait d’abord lancer activement un service tiers. » Il a ajouté que même cela avait été entièrement corrigé côté serveur.

Plus tard, une entreprise de sécurité, NebuSec, a publié une analyse technique selon laquelle ses chercheurs ont réussi à exécuter du code hors du nouveau filtre de deux façons : l’une par un bug des widgets que le filtre ne couvre pas, l’autre en enchaînant un bug des widgets avec un bug du noyau du téléphone. Dans leur vidéo, le widget d’un bot sur 13.2.2 (7303) contourne le filtre et ouvre la calculatrice du téléphone ; ils l’ont exécuté sur un serveur de test de Telegram, puisque seuls les bots approuvés peuvent envoyer des widgets sur le service en production. The Hacker News l’a rapporté le 17 novembre.

## Qui est concerné

Les utilisateurs de Telegram pour Android (et, d’après le message de Durov, de l’appli Windows) qui reçoivent des widgets de bots. Un contributeur du projet telegram-bot-api a écrit que les bots en général ne sont pour l’instant pas autorisés à utiliser des widgets, même dans les discussions privées ; The Hacker News n’a trouvé aucun message ultérieur disant que cette limite avait été levée.

## Ce que l’on peut faire

Le directeur général de Telegram dit que le problème a été entièrement corrigé sur les serveurs de Telegram. Kaspersky, cité par The Hacker News, a dit avoir détecté une exploitation présumée d’une faille des widgets lorsque des personnes consultaient certains canaux Telegram, dans laquelle un script téléchargeait le logiciel malveillant WebRAT, et a conseillé de ne pas exécuter de widgets tant qu’un correctif n’est pas publié. Son avertissement ne nomme ni la faille ni la version concernée.

## Ce qui est contesté ou inconnu

Durov dit que le problème n’existe pas ; son message est antérieur à la démonstration de NebuSec. NebuSec garde les détails pour elle, ne cite aucun CVE, ne dit pas si elle a signalé les bugs à Telegram, ni ce que son code pouvait atteindre au-delà de l’ouverture de la calculatrice, ni si l’utilisateur devait d’abord lancer le bot ou toucher le widget. The Hacker News a constaté que, dans le code source publié de la 13.2.2, le filtre est réglé en mode audit : il bloque toujours le lancement de nouveaux programmes ou processus, mais se contente d’enregistrer les autres appels listés et les laisse s’exécuter. Le code publié le confirme, avec le commentaire « Audit pour l’instant ». Il n’est pas montré que la version que les gens installent utilise le même réglage, et aucune version corrigée n’est indiquée. Le rapport de Kaspersky ne relie l’activité observée à aucune des deux démonstrations.

## Sources

- Telegram, [update to 13.2.2 (7303)](https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335), dépôt Telegram-Android sur GitHub, 12 novembre 2026.
- The Hacker News, [Researchers Claim Two RCE Exploits That Bypass Telegram's New Android Defenses](https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html), 17 novembre 2026.
- Pavel Durov, [message sur sa chaîne Telegram](https://t.me/s/durov/560), 13 novembre 2026.
- Telegram, [Telegram Widgets](https://core.telegram.org/bots/widgets), consulté le 21 décembre 2026.
