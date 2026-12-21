---
title: "Des applis VPN gratuites sur Google Play transformaient secrètement des téléphones en proxys"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "Les chercheurs de HUMAN ont recensé 28 applis de Google Play, dont 17 VPN gratuits, qui transformaient des appareils Android en nœuds de proxy par une bibliothèque de code cachée, PROXYLIB, que LumiApps a ensuite aussi proposée aux éditeurs d’applis comme SDK de monétisation. Google a retiré les 28 et a dit que Play Protect les désactive."
  why: "Un VPN gratuit peut utiliser votre connexion pour le trafic d’autres personnes, et les seuls signes peuvent être un Internet lent ou des sites bloqués."
  disputed: "Le lien avec le vendeur de proxys Asocks est la propre évaluation de HUMAN, et on ne sait pas bien ce que savaient les développeurs de ces applis."
---

## Contexte

Un réseau de proxys résidentiels vend l’usage des connexions internet de personnes ordinaires, pour que le trafic de ses clients semble venir d’adresses domestiques. HUMAN, une entreprise de sécurité, note que des criminels utilisent ces réseaux pour masquer des attaques par pulvérisation de mots de passe (password spraying), de la fraude publicitaire et du bourrage d’identifiants (credential stuffing), et que certains de ces réseaux sont construits en plaçant du code caché dans des applis que les gens installent sans le savoir.

## Ce qui s’est passé

En mai 2023, des chercheurs d’une entreprise de mesure, IAS, ont découvert qu’une appli de VPN gratuite, Oko VPN, transformait les téléphones sur lesquels elle tournait en nœuds de proxy ; Google l’a retirée de Google Play. À partir de là, l’équipe Satori de HUMAN a trouvé 28 autres applis sur Google Play contenant la même bibliothèque de code cachée, qu’elle a nommée PROXYLIB, et a publié ses constats le 26 mars 2024. Malwarebytes rapporte que 17 des 28 étaient des VPN gratuits.

Au démarrage de l’une de ces applis, elle enregistrait le téléphone auprès d’un serveur de contrôle et ouvrait une connexion permanente par laquelle le trafic web d’autres personnes transitait, à l’insu de l’utilisateur. Le code redémarrait avec le téléphone et tournait comme service de premier plan pour rester actif.

À partir de fin mai 2023, HUMAN a vu une version ultérieure proposée comme SDK de « monétisation » par LumiApps, qui utilisait la même infrastructure de serveurs. Les éditeurs d’applis pouvaient l’intégrer à leurs applis, et n’importe qui pouvait envoyer le fichier d’installation d’une appli pour y faire ajouter le SDK, sans le code source. HUMAN a trouvé des centaines d’applis le contenant dans des dépôts d’applis tiers, pour la plupart des versions modifiées d’applis connues, ainsi que plusieurs développeurs qui l’avaient mis dans des applis sur Google Play. HUMAN a aussi trouvé des éléments reliant PROXYLIB à Asocks, une entreprise qui vend des proxys résidentiels : il a vu des requêtes vers Asocks sortir par son propre téléphone de test infecté.

Après les recherches de HUMAN, Google a retiré les 28 applis de Google Play. HUMAN dit que Google Play Protect, activé par défaut sur les appareils Android dotés des services Google Play, protège désormais les utilisateurs contre PROXYLIB et peut avertir au sujet de telles applis ou les bloquer, même quand elles viennent d’ailleurs que de Google Play.

## Qui est concerné

Les utilisateurs d’Android qui ont installé l’une des 28 applis depuis Google Play, pour la plupart des VPN gratuits, ou l’une des applis modifiées contenant le SDK de LumiApps depuis des sites tiers. La liste de noms de paquet de HUMAN comprend des applis comme com.okovpn.app, com.yellowflashvpn, com.fastflyvpn et com.turbotunnelvpn. HUMAN a constaté que la version iOS d’Oko VPN n’était pas malveillante.

## Ce que l’on peut faire

Malwarebytes conseille de désinstaller toute appli de la liste installée avant son retrait de Google Play, de ne pas installer d’applis depuis des sites web tiers et de ne pas installer de VPN gratuits. Il note que les personnes touchées pourraient remarquer une connexion internet lente, parce que d’autres utilisent leur bande passante, et que leur adresse IP pourrait à un moment être bloquée par des sites web. HUMAN renvoie à Google Play Protect, activé par défaut sur les appareils dotés des services Google Play.

## Ce qui est contesté ou inconnu

Le lien avec Asocks est une évaluation de HUMAN : il dit penser que les opérateurs vendent l’accès par l’intermédiaire d’Asocks. Le site web d’Asocks ne donne aucune information sur la façon dont ses proxys résidentiels sont obtenus, note HUMAN. On ne sait pas clairement ce que savait le développeur de chaque appli : le service de LumiApps permettait à n’importe qui d’ajouter le SDK à une appli existante. Le rapport de HUMAN n’indique pas combien de téléphones ont été enrôlés.

## Sources

- BleepingComputer, [article sur les applis de VPN gratuites de Google Play qui transformaient les téléphones en proxys](https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/), mars 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1er avril 2024.
- HUMAN Satori Threat Intelligence, [PROXYLIB and LumiApps Transform Mobile Devices into Proxy Nodes](https://www.humansecurity.com/learn/blog/satori-threat-intelligence-alert-proxylib-and-lumiapps-transform-mobile-devices-into-proxy-nodes/), 26 mars 2024.
