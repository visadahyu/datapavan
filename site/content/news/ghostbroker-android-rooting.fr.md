---
title: "GhostBroker, malware Android d’un faux site d’investissement, peut rooter le téléphone sans rien demander"
date: 2026-12-17
categories: ["malware", "flaws"]
params:
  head: "GhostBroker : ce malware Android peut rooter le téléphone"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html"
  what: "ESET a rapporté le 17 décembre qu’AuroraEx, une plateforme d’investissement en ligne que l’entreprise juge frauduleuse, distribue une appli Android, GhostBroker, qui tente de prendre le contrôle total du téléphone dès son ouverture. L’appli embarque 133 profils d’attaque pour différents téléphones et versions du système et utilise deux failles connues du cœur d’Android, le noyau Linux. Quand une attaque réussit, elle active sans rien demander les accès dont elle a besoin, diffuse l’écran à ses opérateurs et leur permet de toucher l’écran et de saisir du texte. Le même site propose un logiciel malveillant pour iPhone, DarkSwordBroker, déguisé en VPN gratuit nommé AuraTunnel, qui vise les données des portefeuilles de cryptomonnaies et le coffre à mots de passe de l’iPhone."
  why: "Sur un téléphone où l’attaque réussit, les demandes de consentement habituelles d’Android n’apparaissent pas : une fois l’appli ouverte, la personne ne voit qu’un site d’investissement. Les deux failles sont corrigées sur les téléphones Android dont le niveau de correctif de sécurité est celui du 5 novembre 2026 ou un niveau ultérieur. ESET dit que GhostBroker n’a jamais été sur Google Play, et que Play Protect, activé par défaut sur les téléphones dotés des services Google Play, arrête les versions qu’il connaît."
  disputed: "ESET n’a pas pu établir combien de personnes ont été touchées ni où ; au vu du faible nombre de ses détections et de l’inscription sur invitation, l’entreprise pense que la campagne est peut-être assez ciblée. The Hacker News dit qu’on ignore si un téléphone a réellement été compromis. ESET n’a pas testé l’attaque contre l’iPhone sur des versions d’iOS corrigées et non corrigées. Aucune des deux sources ne contient de réponse d’AuroraEx."
---

## Contexte

Android garde chaque appli dans son propre espace fermé, à l’écart des données des autres applis. Rooter un téléphone, c’est obtenir des droits d’administrateur sur tout le système, ce qui fait tomber cette barrière.

Dans l’escroquerie connue sous le nom de « pig butchering », des personnes sont amenées à placer de l’argent sur une fausse plateforme d’investissement, on leur montre des gains inventés, puis elles découvrent qu’elles ne peuvent rien retirer. ESET pense qu’AuroraEx en est une. La plateforme fonctionne depuis au moins mai 2025, et en octobre 2025 le site d’évaluation de courtiers BrokersView a conclu qu’il s’agissait apparemment d’une arnaque.

## Ce qui s’est passé

En octobre 2026, selon ESET, les opérateurs de la plateforme ont dit aux utilisateurs que des pirates l’avaient attaquée, ont suspendu les retraits et ont annoncé une appli mobile comme remède. Le 29 octobre, ils ont proposé l’appli sur leur propre site, et le lendemain ils ont dit que la version web allait fermer. ESET pense que ces histoires étaient très probablement des prétextes pour faire installer le logiciel malveillant. L’entreprise a découvert l’appli Android le 2 novembre et publié son analyse le 17 décembre 2026.

GhostBroker affiche le site d’investissement pendant qu’il attaque le téléphone en arrière-plan. Il utilise deux failles, connues sous les noms de GhostLock (CVE-2026-43499) et Dirty Frag (CVE-2026-43284). S’il obtient les droits root, il :

- active son propre service d’accessibilité, qui peut lire l’écran et saisir du texte ;
- se fait administrateur de l’appareil, ce qui le rend plus difficile à désinstaller ;
- s’autorise à capturer l’écran et le diffuse avec scrcpy, un outil légitime de recopie d’écran, sans la demande de consentement ni l’indicateur habituels ;
- reçoit de ses opérateurs des touchers, des balayages et du texte, au moyen d’une copie modifiée du projet open source vitRemote.

ESET avertit que les opérateurs pourraient ainsi obtenir des mots de passe, des codes PIN et des codes à usage unique, et déplacer de l’argent depuis des applis bancaires et de portefeuille. Les droits root sont perdus au redémarrage du téléphone, mais tant que l’appli reste installée, elle peut attaquer de nouveau. Forcer l’arrêt de l’appli ne met pas forcément fin à la diffusion.

L’appli pour iPhone fonctionne comme un VPN, mais elle tente aussi de récupérer le trousseau, où iOS conserve les mots de passe enregistrés, ainsi que l’appli Notes d’Apple et les données de plus de 150 applis de portefeuille de cryptomonnaies.

## Qui est concerné

Les profils de GhostBroker couvrent des modèles de Samsung, Google, vivo et iQOO, OPPO, Xiaomi, Redmi et OnePlus, dont des modèles haut de gamme récents. Le succès dépend du modèle, du micrologiciel, de la version du noyau et de la correction ou non des failles. Le logiciel malveillant pour iPhone est écrit pour sauter sa collecte principale de données sur iOS 17.8 ou ultérieur dans la version 17, 18.7.2 ou ultérieur dans la version 18, et 26.6.2 ou ultérieur dans la version 26. Des éléments en chinois donnent à penser à ESET que des sinophones pourraient figurer parmi les principales cibles.

## Ce que l’on peut faire

ESET conseille de se méfier des offres d’investissement, de ne pas installer d’applis de sources non fiables et d’installer les dernières mises à jour de sécurité. Sur Android, vérifier si le niveau de correctif du 5 novembre 2026 ou un niveau ultérieur est disponible pour le téléphone.

Pour supprimer GhostBroker, ESET donne cet ordre :

1. Dans les paramètres de sécurité du téléphone, trouver la liste des applis d’administration de l’appareil et désactiver AURORAEX.
2. Dans les paramètres d’accessibilité, désactiver le service nommé vitRemote remote control.
3. Désinstaller l’appli et redémarrer le téléphone.

Sur un iPhone, supprimer l’appli AuraTunnel, retirer tout profil de développeur installé avec elle et mettre iOS à jour.

La suppression n’annule pas un vol. ESET recommande de changer ses mots de passe depuis un appareil de confiance, d’utiliser la connexion en deux étapes, de vérifier les opérations sur ses comptes et de transférer ses cryptomonnaies vers un portefeuille nouvellement créé.

## Ce qui est contesté ou inconnu

On ne connaît ni le nombre des victimes ni leurs pays. ESET situe le début de la diffusion de GhostBroker à la fin octobre 2026, avec une confiance moyenne. L’entreprise pense que des utilisateurs d’iPhone ont pu être guidés dans l’installation par le service client de la plateforme, car le site ne donne aucune instruction. Le code d’attaque semble provenir de projets publics ; ESET n’a aucun élément indiquant que leurs développeurs soient impliqués.

## Sources

- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17 décembre 2026.
- The Hacker News, [Investment Scam Spreads Android Rooting and iOS Malware Targeting 150+ Crypto Wallet Apps](https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html), 21 décembre 2026.
