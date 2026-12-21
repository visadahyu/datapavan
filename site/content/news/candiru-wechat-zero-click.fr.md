---
title: "Citizen Lab trouve un exploit zéro clic pour WeChat sur Android que Candiru semble avoir produit ; corrigé dans la version 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab a rapporté le 17 décembre que la société de logiciels espions Candiru semble avoir produit un exploit qui exécutait du code dans WeChat pour Android avec tous les privilèges de l’appli. Une URL d’avatar spécialement conçue et une demande d’ami déclenchaient deux failles sur les serveurs de WeChat et quatre dans l’appli, dont l’une dans une copie obsolète de la bibliothèque SQLCipher ; la victime n’avait qu’à ouvrir WeChat ou à y revenir. Citizen Lab a trouvé la console de l’exploit et ses journaux sur un serveur qui semblait exploité par Candiru. Les journaux montraient que l’exploit avait été lancé contre des numéros en Israël, en Finlande, en Chine et au Yémen, mais Citizen Lab estime que le serveur n’a probablement pas été utilisé par un client de Candiru et a pu servir au développement, à des tests ou à des démonstrations du produit."
  why: "Citizen Lab a prévenu Tencent le 1er octobre et a vérifié que la chaîne était bloquée sur les serveurs de WeChat au plus tard le 10 octobre. Il a constaté que l’appli installée depuis Google Play était elle aussi vulnérable. Les correctifs de l’appli sont d’abord arrivés dans une réédition de la 8.0.79, puis dans la 8.0.80 et les versions suivantes. Citizen Lab appelle à installer les dernières mises à jour ; The Hacker News conseille de vérifier qu’on a la 8.0.80 ou une version ultérieure, car la seule mention 8.0.79 ne montre pas quel build tourne sur un téléphone. Ignorer ou refuser la demande d’ami ne protégeait pas."
  disputed: "Tencent a dit à WIRED, selon The Hacker News, que l’impact était limité, qu’un correctif complet est en place et que les utilisateurs n’ont rien à faire ; il n’a donné aucun chiffre. Ni les journaux ni le rapport de Citizen Lab ne montrent qu’un téléphone a été infecté, et on ne sait pas si un client a jamais utilisé l’exploit contre de vraies personnes. Integrity Partners, qui a racheté les actifs de Candiru en 2025, n’a pas répondu à WIRED."
---
