---
title: "Applis VPN gratuites pour Android : des fuites dans 29 sur 281"
date: 2026-12-28
categories: ["vpns", "data"]
params:
  head: "Applis VPN gratuites Android : des fuites dans 29 sur 281"
  source: "Conférence au 40C3 (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps"
  source2: "Wang et al. (NDSS 2026)"
  link2: "https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf"
  what: "Sur 281 applis VPN gratuites et populaires de Google Play, 29 laissaient fuir du trafic qu’elles auraient dû protéger, ont constaté des chercheurs de trois universités. Quatre d’entre elles utilisaient un tunnel sans aucun chiffrement. Cinq applis récupéraient leurs réglages VPN sans chiffrement, ce qui permet à quelqu’un sur le même réseau de détourner la connexion vers un serveur à lui. L’étude a été publiée en février 2026 et présentée de nouveau au congrès 40C3 le 28 décembre. Les applis ont été choisies dans les résultats de recherche de Google Play de novembre 2024 et testées avant la parution de l’article ; elles ont donc pu changer depuis."
  why: "Une appli VPN traite tout le trafic internet d’un téléphone. Celui qui en utilise une déplace sa confiance du fournisseur d’accès à l’éditeur de l’appli. Les plus graves de ces défauts ne se voient pas dans l’appli, note The Hacker News. Un badge ne règle pas non plus la question : onze des applis étudiées avaient reçu le badge de Google Play pour un examen de sécurité indépendant, dit la présentation de la conférence."
  disputed: "Google a dit à The Hacker News en juillet qu’il agit quand il constate qu’une appli a enfreint ses règles. Il n’a pas dit s’il examinerait les applis nommées par ce média. À cette date, deux des cinq applis aux réglages non chiffrés ne les transmettaient plus ainsi, a montré un nouveau test des chercheurs. On ne sait pas comment les applis se comportent aujourd’hui."
---

## Contexte

Un VPN envoie le trafic d’un téléphone par un tunnel chiffré jusqu’au serveur du fournisseur, si bien que le fournisseur d’accès ou le propriétaire d’un réseau Wi-Fi ne peut pas le lire. Le fournisseur du VPN prend alors leur place.

Des chercheurs de l’université du Michigan, de l’université du Nouveau-Mexique et de l’IIT Delhi ont construit un système, MVPNalyzer, pour vérifier à quel point les applis VPN Android remplissent ce rôle. Ils ont testé des applis qui fonctionnent sans compte ni paiement, sur des téléphones sous Android 14.

## Ce qui s’est passé

**Fuites.** 24 applis laissaient sortir du tunnel des requêtes DNS, qui montrent quels sites quelqu’un visite. Six laissaient sortir du trafic du navigateur, et quatre avaient des tunnels sans chiffrement. Certaines applis appartiennent à plusieurs de ces groupes ; au total, elles sont 29.

**Données non chiffrées.** 61 applis envoyaient certaines données sans chiffrement hors du tunnel. Pour cinq d’entre elles, cela comprenait le fichier des réglages VPN. Quelqu’un sur le même réseau pourrait le remplacer et mener le téléphone vers un serveur à lui. Les chercheurs ont confirmé sur leurs propres téléphones que cela fonctionne.

**Faciles à reconnaître.** 143 applis pouvaient être reconnues comme VPN par des moyens simples, par exemple les ports qu’elles utilisent. Environ deux tiers d’entre elles affirment, ouvertement ou implicitement, contourner les blocages.

**Pistage.** 76 applis envoyaient l’identifiant publicitaire du téléphone. 246 applis, soit plus de 80 pour cent, contactaient des adresses figurant sur des listes de services de publicité et de pistage.

**Les cinq applis.** The Hacker News les a nommées en juillet, avec leurs noms de paquet, car plusieurs portent le même nom que d’autres applis. Dans le nouveau test des chercheurs à ce moment-là :

- VPN Pro (com.nebulatech.voocvpnpro) et Hexa VPN (com.secure.vpn.proxy) n’envoyaient plus le fichier sans chiffrement.
- BambooVPN: Turbo Fast VPN (free.vpn.unblock.proxy.bamboovpn), Free VPN (com.appoxide.freevpn) et 101 VPN (com.shwe.vpn101) le faisaient encore.

BambooVPN et VPN Pro avaient répondu aux chercheurs et promis de passer à HTTPS. Les trois autres n’avaient pas répondu. Tout cela décrit la situation de juillet 2026, pas celle d’aujourd’hui.

## Qui est concerné

Les personnes qui utilisent l’une des applis dans lesquelles l’étude a trouvé un problème. Selon le décompte de l’article, ces applis ont été installées plus de 2,2 milliards de fois ; les 24 qui ont des fuites DNS représentent 360 millions d’installations. L’étude ne porte que sur des applis Android gratuites et ne dit rien des applis pour iPhone.

## Ce que l’on peut faire

- Chercher l’appli dans le tableau de la dernière page de [l’article](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf). Il nomme les applis par type de problème et ajoute le nom de paquet quand plusieurs portent le même nom. Il montre ce qui a été trouvé à l’époque, pas ce qu’est une appli aujourd’hui. Quatre des cinq applis ci-dessus n’y figurent pas sous les noms que donne The Hacker News ; l’absence d’un nom ne met donc pas une appli hors de cause.
- Préférer un fournisseur qui a publié un audit de sécurité indépendant et récent, conseille The Hacker News, et se méfier des applis gratuites pleines de publicités.
- Prendre un badge « Verified » ou la promesse de ne garder aucun journal comme un point de départ, pas comme une preuve.

## Ce qui est contesté ou inconnu

Les chiffres diffèrent par endroits. The Hacker News parle de 169 applis faciles à reconnaître et de 2,4 milliards d’installations ; l’article en donne 143 et 2,2 milliards, et le présent texte suit l’article.

Google a dit à The Hacker News que le badge signifie qu’une appli a réussi une évaluation de sécurité faite par un laboratoire de l’App Defense Alliance. La présentation de la conférence ne dit pas quelles sont les onze applis qui avaient le badge ni quels problèmes y ont été trouvés.

L’article dit que les chercheurs ont informé les fournisseurs des défauts qui peuvent être exploités, mais pas du pistage ni de la facilité avec laquelle une appli est reconnue. On ne sait pas ce qui a changé depuis le nouveau test de juillet.

## Sources

- Aaron Ortwein, [Can You Trust Your VPN? An Audit of 281 Android VPN Apps](https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps), conférence au 40C3, 28 décembre 2026.
- Wayne Wang, Aaron Ortwein, Enrique Sobrados et d’autres, [MVPNalyzer: An Investigative Framework for Auditing the Security & Privacy of Mobile VPNs](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf), NDSS Symposium, février 2026.
- The Hacker News, [Study of 281 Free Android VPN Apps Finds Traffic Leaks, Unencrypted Data, and Tracking](https://thehackernews.com/2026/07/study-of-281-free-android-vpn-apps.html), 10 juillet 2026, mis à jour le 12 juillet 2026.
