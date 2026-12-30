---
title: "Google perturbe IPIDEA, un réseau de proxy bâti sur des applis ordinaires"
date: 2026-01-29
categories: ["malware", "data"]
params:
  head: "IPIDEA : Google perturbe un réseau de proxys dans des applis"
  source: "Google Threat Intelligence Group"
  link: "https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network"
  source2: "iTnews"
  link2: "https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262"
  what: "Google a engagé une action en justice contre IPIDEA et identifié plus de 600 applis Android dont le code s’y connectait, souvent par des SDK qui payaient les développeurs au téléchargement. Les téléphones de leurs utilisateurs pouvaient transporter le trafic d’inconnus. Google dit que Play Protect, sur les appareils certifiés, signale et supprime désormais les applis connues pour les utiliser."
  why: "Une appli que vous avez choisie pour autre chose peut prêter votre connexion à d’autres, et ce trafic est lié à votre adresse."
  disputed: "IPIDEA nie avoir jamais exploité ou contrôlé un botnet et dit que Google ne l’a pas contactée au préalable. L’entreprise admet que les réseaux ouverts peuvent faire l’objet d’abus et que certains revendeurs n’appliquent pas entièrement ses contrôles des clients."
---

## Contexte

Un réseau de proxys résidentiels vend l’usage de connexions internet domestiques ordinaires : le trafic d’un client sort par le téléphone, l’ordinateur ou le boîtier TV de quelqu’un et semble venir de l’adresse de ce foyer. Le Google Threat Intelligence Group (GTIG) explique que ces réseaux ont besoin de code tournant sur des millions d’appareils grand public. Ce code y arrive préchargé sur les appareils, par des applis qui contiennent un code de proxy caché, ou par des applis qui paient les gens pour leur « bande passante inutilisée ».

## Ce qui s’est passé

Le 29 janvier 2026, le GTIG a annoncé que Google et ses partenaires avaient agi cette semaine-là contre IPIDEA, qu’il considère comme l’un des plus grands réseaux de proxys résidentiels au monde. Google a engagé une action en justice pour faire fermer des domaines servant à contrôler des appareils et à faire transiter du trafic par eux, ainsi que des domaines servant à commercialiser les produits d’IPIDEA ; a partagé des détails techniques sur les kits logiciels d’IPIDEA avec des plateformes, les forces de l’ordre et des chercheurs ; et a fait en sorte que Google Play Protect avertisse les utilisateurs au sujet des applis connues pour contenir ces kits, les supprime et bloque les nouvelles installations. Le GTIG estime que cela a réduit de plusieurs millions le parc d’appareils à la disposition des opérateurs.

Le GTIG dit que les mêmes personnes contrôlent une série de marques de proxy et de VPN qui semblent indépendantes, ainsi que plusieurs kits de développement logiciel (SDK) que les développeurs peuvent intégrer à leurs applis contre rémunération, généralement par téléchargement : Castar SDK, Earn SDK, Hex SDK et Packet SDK. Dès qu’une appli contient l’un de ces kits, l’appareil devient un nœud de sortie du réseau, tandis que l’appli continue de faire son travail habituel. Le GTIG a trouvé plus de 600 applis Android, provenant de plusieurs sources de téléchargement, dont le code se connecte aux serveurs de contrôle du réseau ; la plupart étaient des utilitaires, des jeux et des applis de contenu ordinaires. Certaines applis de VPN gratuites des mêmes opérateurs, comme Galleon VPN et Radish VPN, rattachaient aussi les appareils au réseau sans information claire. Le GTIG a également trouvé 3 075 fichiers Windows qui contactaient le réseau.

Le GTIG dit que les kits d’IPIDEA ont aidé à ajouter des appareils à des botnets comme BadBox 2.0, Aisuru et Kimwolf, et qu’en une semaine de janvier 2026 il a vu plus de 550 groupes malveillants utiliser des nœuds de sortie d’IPIDEA pour masquer leur activité.

## Qui est concerné

Les personnes ayant des applis contenant ces kits, sous Android et d’autres systèmes, et les propriétaires d’appareils non certifiés comme des boîtiers TV munis d’un logiciel de proxy caché. Le GTIG dit que ces utilisateurs prêtent leur adresse aux activités d’autrui, ce qui peut les faire signaler ou bloquer, et qu’un trafic qu’ils ne contrôlent pas passe par leur appareil ; son analyse a montré que le proxy d’IPIDEA envoyait aussi du trafic vers les appareils eux-mêmes, ce qui peut exposer d’autres appareils du même réseau domestique.

## Ce que l’on peut faire

Le GTIG conseille de se méfier fortement des applis qui paient pour la « bande passante inutilisée » ou le « partage de votre internet » ; d’utiliser les boutiques d’applis officielles ; de vérifier les autorisations des applis de VPN et de proxy tierces ; de laisser Google Play Protect activé ; et d’acheter les appareils connectés comme les boîtiers TV auprès de fabricants réputés, en vérifiant si l’appareil est certifié Play Protect.

## Ce qui est contesté ou inconnu

IPIDEA, qui selon iTnews fait partie de Jiangsu Aidi Information Technology, a répondu par une déclaration sur son site web. Elle a dit n’avoir jamais exploité ni contrôlé de botnet et ne jamais le faire, a nié être l’opérateur ou le fournisseur technologique de BadBox 2.0, et a dit que le GTIG ne l’avait pas contactée avant de publier. Elle a dit que les applis utilisant son SDK doivent informer les utilisateurs au premier lancement que leur appareil peut servir de nœud de sortie, et qu’elle vérifie l’identité de ses clients, tout en admettant que certains revendeurs n’appliquent pas strictement ces vérifications. Elle a reconnu que tout réseau ouvert peut faire l’objet d’abus. Le GTIG note que les recoupements entre réseaux de proxys rendent difficiles le comptage et l’attribution exacts. iTnews a rapporté le 4 février 2026 que le site institutionnel d’IPIDEA était devenu inaccessible.

## Sources

- Google Threat Intelligence Group, [No Place Like Home Network: Disrupting the World's Largest Residential Proxy Network](https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network), 29 janvier 2026.
- iTnews, [Global proxy operator IPIDEA denies Google's malicious intent allegations](https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262), 30 janvier 2026, mis à jour le 4 février 2026.
