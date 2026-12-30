---
title: "Une étude regroupe en trois familles des applis VPN totalisant plus de 700 millions de téléchargements"
date: 2025-08-14
categories: ["vpns", "flaws"]
params:
  head: "VPN à plus de 700 M de téléchargements : trois familles"
  source: "Mixon-Baca, Knockel and Crandall (FOCI 2025)"
  link: "https://petsymposium.org/foci/2025/foci-2025-0008.php"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/"
  what: "Des chercheurs ont regroupé des applis VPN Android, totalisant plus de 700 millions de téléchargements sur Google Play, en trois familles qui ressemblent à des entreprises distinctes. Certaines partagent des mots de passe inscrits dans le code qui, selon leur article, pourraient permettre à un attaquant de déchiffrer le trafic."
  why: "Une appli VPN voit tout votre trafic, et sa fiche dans la boutique peut ne pas montrer qui la gère ni à quel point elle vous protège."
  disputed: "Help Net Security a ensuite précisé que les fournisseurs étudiés ne cachent pas tous délibérément à qui ils appartiennent. Par ailleurs, le développeur de Snap VPN a dit au Tech Transparency Project en 2025 qu’il agit de façon indépendante et n’a aucun lien avec Qihoo 360."
---

## Contexte

Une appli de VPN transporte tout le trafic internet d’un téléphone, ses utilisateurs doivent donc faire confiance à celui qui la gère. Des rapports antérieurs, de VPN Pro puis du Tech Transparency Project (TTP), avaient relié plusieurs fournisseurs de VPN apparemment distincts, dont Innovative Connecting, Autumn Breeze et Lemon Clove, à un même propriétaire et à Qihoo 360, une entreprise de sécurité chinoise que les États-Unis ont sanctionnée en juin 2020. Shadowsocks, un protocole utilisé par beaucoup de ces applis, a été conçu pour contourner la censure, non pour garder le trafic confidentiel, comme le soulignent les chercheurs.

## Ce qui s’est passé

Dans un article présenté à l’atelier FOCI 2025, Benjamin Mixon-Baca, de l’Arizona State University, Jeffrey Knockel, de Citizen Lab et du Bowdoin College, et Jedidiah Crandall, de l’Arizona State University, ont étudié des applis de VPN Android populaires. À partir de registres d’entreprises, du code des applis et de leur trafic réseau, ils ont regroupé des fournisseurs apparemment distincts en trois familles, dont les applis cumulent plus de 700 millions de téléchargements sur Google Play.

- **Famille A :** Innovative Connecting, Autumn Breeze et Lemon Clove, avec huit applis dont Turbo VPN, VPN Proxy Master, Snap VPN et VPN Monster. Les applis avaient un code presque identique et des serveurs communs. Elles contenaient un mot de passe Shadowsocks inscrit en dur dans le code, chiffré avec des réglages faibles et obsolètes. Les chercheurs ont montré qu’une personne connaissant ce mot de passe et capable d’observer le trafic entre l’appli et son serveur peut le déchiffrer. Même sans l’autorisation de localisation, les applis recherchaient le code postal de l’adresse IP publique de l’utilisateur et l’envoyaient à un serveur Firebase, alors que leurs règles de confidentialité disaient ne collecter aucune adresse.
- **Famille B :** cinq fournisseurs avec huit applis, dont Global VPN, XY VPN et Super Z VPN. Elles ne prennent en charge que Shadowsocks, choisissent l’un de 14 mots de passe inscrits en dur dans le code, et tous leurs serveurs sont chez un même hébergeur. Les règles de confidentialité de deux de ces applis mentionnent explicitement Innovative Connecting.
- **Famille C :** deux fournisseurs, derrière X-VPN et Fast Potato VPN, qui partagent un protocole de tunnel maison, la même clé prépartagée et les mêmes protections du code.

Les applis des trois familles étaient aussi exposées à une attaque permettant à une personne présente sur le réseau de déduire avec qui le téléphone communique. Help Net Security a rendu compte de l’article le 19 août 2025.

## Qui est concerné

Les utilisateurs des applis Android citées, téléchargées sur Google Play, dans n’importe quel pays. Les chercheurs notent qu’avec un mot de passe inscrit en dur, les communications des utilisateurs peuvent être plus exposées aux écoutes que sans aucun VPN. Ils ont aussi trouvé trois des applis analysées sans lien apparent avec d’autres VPN.

## Ce que l’on peut faire

Les chercheurs conseillent aux utilisateurs d’éviter pour l’instant le Shadowsocks de ces fournisseurs jusqu’à ce qu’ils corrigent les problèmes, et aux utilisateurs soucieux de leur vie privée d’éviter Shadowsocks de manière plus générale, y compris dans ces applis, puisqu’il n’a pas été conçu pour la confidentialité. Ils ajoutent que les fournisseurs de VPN qui utilisent Shadowsocks devraient être transparents avec les utilisateurs sur ses risques.

## Ce qui est contesté ou inconnu

Le 29 août 2025, Help Net Security a modifié son article pour préciser que tous les fournisseurs qu’il évoquait ne dissimulent pas délibérément leur propriétaire, et que les chercheurs n’ont pas trouvé de liens cachés entre toutes les applis étudiées. En juin 2025, Autumn Breeze, indiquée comme développeur de Snap VPN sur Google Play, a dit au TTP qu’elle est immatriculée à Singapour, qu’elle « fonctionne de manière indépendante » et qu’elle « n’a aucune affiliation avec Qihoo 360 ». Le TTP écrit que Qihoo 360 a un temps acquis Autumn Breeze et semble l’avoir vendue en 2020, peu après les sanctions, mais que les registres d’Autumn Breeze continuaient de mentionner un dirigeant dont le nom correspond à celui d’une personne qui dirigeait l’unité de sécurité mobile de Qihoo 360. L’article ne dit pas si les fournisseurs ont corrigé les problèmes après la publication.

## Sources

- Benjamin Mixon-Baca, Jeffrey Knockel et Jedidiah R. Crandall, [Hidden Links: Analyzing Secret Families of VPN Apps](https://petsymposium.org/foci/2025/foci-2025-0008.php), Free and Open Communications on the Internet (FOCI) 2025, numéro 2, pages 18–27.
- Help Net Security, [Android VPN apps used by millions are covertly connected AND insecure](https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/), 19 août 2025, mis à jour le 29 août 2025.
- Tech Transparency Project, [Spot Check: Apple and Google Still Have a Chinese VPN Problem](https://www.techtransparencyproject.org/articles/spot-check-apple-and-google-still-have-a-chinese-vpn-problem), 12 juin 2025.
