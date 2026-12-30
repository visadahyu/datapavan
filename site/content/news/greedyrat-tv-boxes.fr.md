---
title: "GreedyRat transforme des box TV Android bon marché en proxys et en téléphones virtuels loués"
date: 2026-11-30
categories: ["malware"]
params:
  head: "GreedyRat transforme des box TV Android en proxys"
  source: "XLab, Qianxin"
  link: "https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/"
  source2: "Security Affairs"
  link2: "https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html"
  what: "XLab, de Qianxin, a décrit un botnet qui vend la bande passante de box TV Android infectées via en moyenne 6 à 8 services de partage de bande passante par box, et y fait tourner des téléphones virtuels mis en location. Un compte des opérateurs montrait plus de 450 000 appareils actifs le 28 septembre, presque tous sur des connexions domestiques ; le Brésil avait la plus grande part de ses requêtes DNS. Parmi les modèles infectés figurent les box T95MAX, T95N, MXQ PRO, A95X F3 et HK1 RBOX et le projecteur hy320."
  why: "L’infection peut venir avec l’appareil : un modèle de box a téléchargé le logiciel malveillant lors d’une mise à jour du micrologiciel, et le groupe vend aussi ses propres box."
  disputed: "XLab n’a pas reproduit l’infection par la mise à jour du micrologiciel et ne peut dire si le serveur d’un fabricant a été compromis ou si un fabricant y a pris part ; selon lui, les préfixes d’adresses MAC qu’il cite ne montrent pas que leurs titulaires sont impliqués. Les nombres d’appareils sont ses estimations. Des agences partenaires ont pris le contrôle d’un domaine central le 9 novembre, mais XLab avertit que les opérateurs peuvent reprendre la main via les canaux de mise à jour."
---

## Contexte

Certains services versent aux gens un petit « revenu passif » en échange du partage de leur connexion internet ; XLab, le laboratoire de recherche sur les menaces de l’entreprise de sécurité chinoise Qianxin, note que leur activité revient en fait à un réseau de proxys résidentiels, qui vend un accès passant par des connexions domestiques ordinaires. Le proxyjacking consiste à utiliser de tels services sur un appareil sans l’autorisation de son propriétaire. Les boîtiers Android TV bon marché, qui se branchent sur un téléviseur, sont une cible fréquente des botnets.

## Ce qui s’est passé

Le 14 juillet 2026, XLab a capturé un programme suspect nommé « daemon12138 ». Il s’est révélé être un nouveau type de botnet pour boîtiers Android TV, que XLab a nommé GreedyRat parce qu’il installe sur chaque appareil infecté de six à huit kits de partage de bande passante, parmi les 15 kits différents qu’il a trouvés, dont Pawns et Repocket. XLab a publié son rapport le 30 novembre 2026.

GreedyRat gagne de l’argent de plusieurs façons : il vend la bande passante des boîtiers via ces services, à l’insu de leurs propriétaires ; il vend directement à des clients des proxys résidentiels et des « téléphones cloud » ; et il clique sur des publicités. Les téléphones cloud sont des téléphones Android virtuels qu’il fait tourner dans les boîtiers infectés, avec QEMU ou Docker, pour des activités comme les faux engagements, la création de comptes en masse et la fraude financière. XLab dit que c’est la première fois qu’on voit une ferme de téléphones cloud bâtie sur un grand nombre d’appareils réels compromis. Ses échantillons prennent aussi en charge les attaques DDoS. Le groupe exploite sa propre plateforme de vente de boîtiers Android, promue avec le slogan « nos boîtiers vous font gagner de l’argent », qui lui permet de préinstaller le logiciel malveillant.

XLab a trouvé les premiers échantillons en août 2023 ; un domaine de commande est résolu depuis novembre 2022. Grâce aux statistiques des comptes sur ces services, il a compté le 28 septembre 2026 plus de 450 000 appareils infectés actifs pour un seul compte, dont 97,9 % sur des connexions résidentielles, et a recueilli plus de 660 000 adresses réseau (MAC) d’appareils. Le 9 novembre 2026, selon XLab, des agences partenaires ont pris le contrôle du domaine principal aibigdatausa, et les opérateurs ont temporairement perdu le contrôle.

## Qui est concerné

Les propriétaires de boîtiers Android TV. XLab a confirmé des infections sur les boîtiers T95MAX, T95N, MXQ PRO, A95X F3 et HK1 RBOX et sur le projecteur hy320 équipé du firmware TXCZ. En 2025, un utilisateur des forums XDA a découvert qu’un boîtier A95X F3 Air avait téléchargé automatiquement une mise à jour de firmware, A95X_F3_AIR_M-9.0.0-202502281521, qui contenait le logiciel malveillant. D’après les requêtes DNS, les pays les plus touchés étaient le Brésil (19,4 %), l’Afrique du Sud, la Colombie, le Venezuela, l’Argentine, l’Espagne, les États-Unis, l’Équateur, l’Ouzbékistan et le Chili ; les États-Unis arrivaient en tête pour la bande passante utilisée.

## Ce que l’on peut faire

XLab suggère aux propriétaires de boîtiers Android de vérifier si l’adresse MAC de leur appareil commence par l’un des quatre préfixes qu’il a trouvés dans 83,4 % des appareils infectés : c4:2a:fe, cc:f3:05, 00:1a:79 ou 68:1d:ef. Si c’est le cas, et que le boîtier rame souvent sans raison claire, il conseille d’être vigilant et d’utiliser les détails techniques de son rapport pour vérifier davantage. Security Affairs note que l’infection peut avoir lieu avant l’achat de l’appareil.

## Ce qui est contesté ou inconnu

XLab n’a pas reproduit l’infection par la mise à jour de firmware, il ne peut donc pas dire si le serveur de mise à jour du fabricant a été compromis ou si le fabricant lui-même exploite GreedyRat. Il souligne que les préfixes d’adresses MAC ne signifient pas que les entreprises qui les ont enregistrés sont impliquées, car la fabrication sous contrat et la vente en marque blanche sont courantes dans le secteur de ces boîtiers. Le chiffre de 450 000 provient d’un seul compte ; XLab, avec prudence, décrit le botnet comme comptant plus de 100 000 appareils actifs chaque jour. Il avertit que, bien que le domaine principal ait été saisi, les opérateurs peuvent envoyer de nouveaux échantillons par le canal de mise à jour des boîtiers et reprendre le contrôle, et que les produits de sécurité courants détectent mal les échantillons de GreedyRat.

## Sources

- XLab, Qianxin, [Greedyrat Turns Android TV Boxes Into a Money-Printing Cloud Phone Farm & Proxyjacking Empire](https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/), 30 novembre 2026.
- Security Affairs, [GreedyRat Malware Uses Android TV Boxes for Proxy Fraud and Cloud Phone Farms](https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html), 2 décembre 2026.
