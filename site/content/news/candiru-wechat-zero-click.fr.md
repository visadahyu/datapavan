---
title: "Citizen Lab trouve un exploit zéro clic pour WeChat sur Android que Candiru semble avoir produit ; corrigé dans la version 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  head: "WeChat pour Android : exploit zéro clic, corrigé en 8.0.80"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab a rapporté le 17 décembre que la société de logiciels espions Candiru semble avoir produit un exploit qui exécutait du code dans WeChat pour Android avec tous les privilèges de l’appli. Une URL d’avatar spécialement conçue et une demande d’ami déclenchaient deux failles sur les serveurs de WeChat et quatre dans l’appli, dont l’une dans une copie obsolète de la bibliothèque SQLCipher ; la victime n’avait qu’à ouvrir WeChat ou à y revenir. Citizen Lab a trouvé la console de l’exploit et ses journaux sur un serveur qui semblait exploité par Candiru. Les journaux montraient que l’exploit avait été lancé contre des numéros en Israël, en Finlande, en Chine et au Yémen, mais Citizen Lab estime que le serveur n’a probablement pas été utilisé par un client de Candiru et a pu servir au développement, à des tests ou à des démonstrations du produit."
  why: "Citizen Lab a prévenu Tencent le 1er octobre et a vérifié que la chaîne était bloquée sur les serveurs de WeChat au plus tard le 10 octobre. Il a constaté que l’appli installée depuis Google Play était elle aussi vulnérable. Les correctifs de l’appli sont d’abord arrivés dans une réédition de la 8.0.79, puis dans la 8.0.80 et les versions suivantes. Citizen Lab appelle à installer les dernières mises à jour ; The Hacker News conseille de vérifier qu’on a la 8.0.80 ou une version ultérieure, car la seule mention 8.0.79 ne montre pas quel build tourne sur un téléphone. Ignorer ou refuser la demande d’ami ne protégeait pas."
  disputed: "Tencent a dit à WIRED, selon The Hacker News, que l’impact était limité, qu’un correctif complet est en place et que les utilisateurs n’ont rien à faire ; il n’a donné aucun chiffre. Ni les journaux ni le rapport de Citizen Lab ne montrent qu’un téléphone a été infecté, et on ne sait pas si un client a jamais utilisé l’exploit contre de vraies personnes. Integrity Partners, qui a racheté les actifs de Candiru en 2025, n’a pas répondu à WIRED."
---

## Contexte

WeChat et son appli sœur Weixin, destinée aux utilisateurs de Chine continentale, sont des messageries qui gèrent aussi les appels, les paiements, les jeux et des mini-applis tierces ; Tencent, leur éditeur, revendique plus de 1,4 milliard d’utilisateurs mensuels. Candiru est une entreprise de logiciels espions. Un exploit sans clic est un exploit qui ne nécessite aucun toucher ni aucune réponse de sa cible.

## Ce qui s’est passé

Le 17 décembre 2026, Citizen Lab, à l’université de Toronto, a publié un rapport intitulé BADFRIEND. Fin septembre 2026, en suivant des serveurs de Candiru pour un rapport précédent, ses chercheurs ont trouvé un serveur en Israël affichant une page intitulée « Panel – WeChat Server ». Le panneau semblait permettre à n’importe quel visiteur de lancer un exploit contre n’importe quel numéro WeChat ; Citizen Lab ne l’a pas testé, mais le panneau exposait des journaux d’où ressortaient en grande partie les bugs utilisés. Citizen Lab a ensuite exécuté lui-même toute la chaîne contre WeChat 8.0.79 téléchargé depuis le site de WeChat et 8.0.77 depuis Google Play, et a réussi à faire exécuter son propre code.

La chaîne comptait six étapes et utilisait deux bugs sur les serveurs de WeChat et quatre dans l’appli Android :

1. L’attaquant a défini l’URL de son avatar public comme un texte contenant des guillemets, que le serveur a accepté.
2. L’attaquant a envoyé à la cible une demande d’ami. Le serveur a copié l’URL brute dans le message qu’il a envoyé, ce qui a permis à l’attaquant d’ajouter un champ de son choix.
3. L’appli de la cible a placé ce champ dans une requête de base de données sans l’échapper, ce qui a permis à l’attaquant d’injecter des commandes dans la base de données.
4. Une faille dans la copie obsolète de la bibliothèque SQLCipher embarquée dans WeChat, corrigée par SQLCipher dans la version 4.15.0 le 28 avril 2026 (CVE-2026-51936), a permis à ces commandes d’écrire dans la base de données de l’appli et de mettre en file d’attente des fichiers à télécharger depuis le serveur de l’attaquant.
5. Quand la cible a ouvert WeChat ou y est revenue, les téléchargements ont eu lieu ; un bug de chemin et une vérification d’intégrité défaillante leur ont permis de remplacer des parties de XWeb, le composant web intégré de WeChat.
6. À l’ouverture suivante, WeChat a chargé la version de l’attaquant, dont le code s’est alors exécuté avec tous les privilèges de WeChat.

Selon Citizen Lab, la seule action requise de la cible était d’ouvrir WeChat ou de le ramener au premier plan. Le XWeb remplacé ne se chargeait toutefois de lui-même que sur un compte ayant déjà ouvert une mini-appli WeChat, un indicateur que conservent les serveurs de WeChat ; sur un compte neuf, il ne se chargeait pas. The Hacker News note qu’ignorer ou refuser la demande d’ami ne protégeait pas.

Citizen Lab a prévenu Tencent le 1er octobre 2026. Les correctifs côté appli sont d’abord apparus dans une version 8.0.79 republiée datée du 8 octobre ; le 10 octobre, Citizen Lab a vérifié que les problèmes côté serveur avaient été atténués ou corrigés ; et la première version régulière contenant les correctifs, la 8.0.80, est sortie le 28 octobre.

## Qui est concerné

La chaîne vise WeChat pour Android. Citizen Lab l’a confirmée contre la 8.0.79 du site de WeChat et la 8.0.77 de Google Play. Les journaux du panneau montraient l’exploit lancé contre des numéros de téléphone en Israël, en Finlande, en Chine et au Yémen. Le rapport ne dit pas jusqu’à quelles versions antérieures remonte la vulnérabilité.

## Ce que l’on peut faire

Citizen Lab exhorte tous les utilisateurs à installer les dernières mises à jour de WeChat. The Hacker News souligne qu’un numéro de version 8.0.79 n’indique pas si un téléphone exécute l’original ou la version republiée corrigée, et qu’avoir la 8.0.80 ou une version ultérieure est la vérification la plus sûre.

## Ce qui est contesté ou inconnu

Citizen Lab estime que le serveur trouvé n’était probablement pas utilisé par un client de Candiru et a pu servir au développement, aux tests ou à des démonstrations ; ni ses journaux ni son rapport ne montrent qu’un téléphone a été infecté, et on ne sait pas si un client a jamais utilisé l’exploit contre de vraies personnes. Tencent a déclaré à WIRED, selon The Hacker News, que « l’impact était limité », qu’un correctif complet est en place et que les utilisateurs n’ont rien à faire ; il n’a donné aucun chiffre. Integrity Partners, qui a racheté les actifs de Candiru en 2025, n’a pas répondu à WIRED. The Hacker News ajoute que le rapport ne dit pas si les changements côté serveur suffisent à eux seuls à protéger entièrement les téléphones encore sur des versions plus anciennes.

## Sources

- Citizen Lab, [BADFRIEND: A Look at Candiru's In-the-Wild Zero-Click Exploit Against Android WeChat Users](https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/) (rapport 197), 17 décembre 2026.
- The Hacker News, [Candiru-Linked WeChat Exploit Enabled Zero-Click Code Execution on Android via Friend Requests](https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html), 17 décembre 2026.
