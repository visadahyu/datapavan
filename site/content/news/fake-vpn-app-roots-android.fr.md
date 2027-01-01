---
title: "Une fausse appli VPN pour Android peut prendre le contrôle total des téléphones sans le correctif de novembre, dit Kaspersky"
date: 2026-12-30
categories: ["malware", "vpns", "flaws"]
params:
  head: "Un faux VPN peut prendre le contrôle d’Android : Kaspersky"
  source: "Kaspersky"
  link: "https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android"
  source2: "Android Security Bulletin"
  link2: "https://source.android.com/docs/security/bulletin/2026/2026-11-01"
  what: "Kaspersky a rapporté le 30 décembre que des personnes qui cherchaient une appli VPN en ont téléchargé une fausse depuis des pages de hameçonnage, sous forme de fichier APK. Selon l’entreprise, l’appli permet aux attaquants de prendre les clés privées de portefeuilles de cryptomonnaies, de voir l’écran, d’utiliser l’appareil photo et le micro, de lire les SMS et d’obtenir la liste des applis installées. Sur les appareils où une faille corrigée par Google en novembre est encore ouverte, les attaquants pourraient obtenir l’accès root, le plus haut niveau de contrôle. Kaspersky ne donne ni le nom de l’appli ni le nombre d’appareils touchés."
  why: "Avec l’accès root, les attaquants peuvent donner des ordres à l’appareil sans que son propriétaire touche ou approuve quoi que ce soit. La faille, CVE-2026-43284, est corrigée sur les appareils Android dont le niveau de correctif de sécurité est celui du 5 novembre 2026 ou un niveau ultérieur. L’appli n’en devient pas inoffensive sur un téléphone à jour : Kaspersky dit que les attaquants peuvent aussi placer une fausse page de connexion par-dessus toute appli que le propriétaire ouvre, pour obtenir un mot de passe."
  disputed: "Le rapport vient de la seule Kaspersky, qui vend une protection contre ce type d’applis. Il ne dit pas dans quels pays l’appli a été trouvée, si de l’argent a été volé ni qui est derrière. ESET a décrit le 17 décembre une autre appli Android qui utilise la même faille, GhostBroker ; aucune des deux entreprises ne fait le lien entre elles."
---

## Contexte

Un APK est le fichier à partir duquel Android installe une appli. Qui le télécharge depuis un site web se passe des contrôles d’une boutique d’applis.

Rooter un téléphone, c’est prendre le contrôle de tout le système, au-delà des barrières qui tiennent une appli à l’écart des données des autres. Google classe la faille utilisée ici comme de gravité élevée ; elle se trouve dans la partie du noyau d’Android qui s’occupe du réseau.

## Ce qui s’est passé

Le 30 décembre 2026, Kaspersky a publié une courte mise en garde avec des images de certaines des pages de hameçonnage, en anglais et en espagnol. Les gens y arrivaient en cherchant une appli VPN.

Sur un appareil sans le correctif, dit Kaspersky, les attaquants pourraient utiliser la faille pour obtenir l’accès root, puis la ligne de commande d’Android, un outil qui reçoit des ordres écrits. Avec les clés privées d’un portefeuille de cryptomonnaies, ils pourraient en retirer l’argent.

**La même faille dans une autre appli.** GhostBroker, décrite par ESET le 17 décembre, venait d’un faux site d’investissement et utilisait cette faille avec une deuxième. L’appli que décrit Kaspersky se fait passer pour un VPN, et Kaspersky ne cite que cette seule faille. Aucune des deux entreprises ne dit qu’elles sont liées.

## Qui est concerné

Les personnes qui ont installé une appli VPN depuis l’une de ces pages, sur n’importe quel type d’appareil Android. L’accès root est possible là où la faille est encore ouverte. Les mises à jour de sécurité n’arrivent pas en même temps sur tous les téléphones, et les modèles plus anciens peuvent ne jamais les recevoir, note VPNCompare.

## Ce que l’on peut faire

- Vérifier le niveau de correctif de sécurité. Sur beaucoup de téléphones, il se trouve dans Paramètres, À propos du téléphone, Version d’Android, à la ligne « Mise à jour de sécurité Android » ; les noms varient selon les fabricants. Le niveau du 5 novembre 2026 ou un niveau ultérieur contient le correctif. Celui du 1er novembre, à lui seul, ne le garantit pas.
- N’installer des applis que depuis des sources fiables et ne pas toucher de liens dont on n’est pas sûr, conseille Kaspersky. Pour les VPN, VPNCompare précise : depuis Google Play, ou par un lien sur le site du fournisseur lui-même, dont on a soigneusement vérifié l’adresse, plutôt que par le premier bouton de téléchargement des résultats de recherche.
- Là où Google Play est bloqué, il reste le site du fournisseur lui-même. Aucune des deux sources ne dit que faire là où ce site est bloqué lui aussi. Une page de téléchargement trouvée par une recherche ne le remplace pas : c’est ainsi que la fausse appli est arrivée jusqu’aux gens.
- Qui a récemment installé un VPN depuis un site inconnu devrait le supprimer et lancer une analyse de sécurité, conseille VPNCompare. Si des signes montrent que le téléphone a été pris en main par d’autres, il juge plus sûr de rétablir la configuration d’usine.
- Il conseille aussi de transférer l’argent d’un portefeuille de cryptomonnaies vers un nouveau portefeuille créé sur un autre appareil, et de changer les mots de passe importants depuis un autre appareil également.

## Ce qui est contesté ou inconnu

Le texte de Kaspersky ne donne pas le nom sous lequel l’appli est apparue ; on ne peut donc pas la chercher par son nom sur un téléphone. Il ne dit pas si l’appli a un jour été dans une boutique, si elle fonctionne comme VPN, ni si la supprimer suffit à mettre fin à une attaque.

La faille elle-même ne fait pas de doute : elle figure dans le bulletin de Google, et ESET a constaté son utilisation dans GhostBroker. VPNCompare, dont viennent les conseils ci-dessus, dit pouvoir toucher une commission sur les liens de son site, qui recommande des VPN.

## Sources

- Kaspersky, [Kaspersky finds a backdoor in a fake VPN app for Android](https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android), 30 décembre 2026.
- Android Open Source Project, [Android Security Bulletin, November 2026](https://source.android.com/docs/security/bulletin/2026/2026-11-01), 2 novembre 2026, mis à jour le 22 décembre 2026.
- VPNCompare, [Fake Android VPN App Can Take Over Phones and Steal Crypto Keys, Kaspersky Warns](https://www.vpncompare.co.uk/fake-android-vpn-app-kaspersky-warning/), 31 décembre 2026.
- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17 décembre 2026.
- Google, [Check & update your Android version](https://support.google.com/android/answer/7680439), lu le 1er janvier 2027.
