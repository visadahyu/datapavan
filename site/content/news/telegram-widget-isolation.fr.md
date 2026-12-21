---
title: "Telegram isole les widgets de messages des bots sur Android après une faille signalée, que son dirigeant dément"
date: 2026-11-12
categories: ["flaws"]
params:
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Les nouveaux widgets de Telegram permettent aux bots d’envoyer de petits programmes qui s’exécutent dans une discussion, sur l’appareil de l’utilisateur. Deux jours après que les bots ont pu en envoyer, un compte nommé V12 a publié une vidéo affirmant que n’importe quel message pouvait désormais exécuter du code. Le code source publié par Telegram pour Android 13.2.2 a ensuite placé le moteur des widgets dans un processus isolé qui lui est propre, avec un filtre d’appels système. Une société de sécurité, NebuSec, dit avoir fait passer du code au-delà de ce filtre de deux façons, démontrées sur un serveur de test."
  why: "Le code du widget d’un bot s’exécute sur le téléphone lui-même : sa sécurité repose donc sur le bac à sable de Telegram. Pour l’instant, seuls des bots approuvés peuvent envoyer des widgets sur le service réel."
  disputed: "Pavel Durov, dirigeant de Telegram, a écrit que le problème n’existe pas, que personne ne pouvait être piraté simplement en recevant un message puisqu’il fallait d’abord lancer un service tiers, et que même cela était entièrement corrigé côté serveur ; son message est antérieur à l’annonce de NebuSec. NebuSec retient pour l’instant les détails des bogues et ne dit pas ce que le code pouvait atteindre. Dans le code source publié de la version 13.2.2, le filtre bloque les nouveaux processus mais se contente d’enregistrer les autres appels listés, a constaté The Hacker News."
---
