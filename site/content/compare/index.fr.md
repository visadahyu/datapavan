---
title: "Quel outil de confidentialité fait quoi sur Android ?"
description: "Datapavan, TrackerControl, PCAPdroid, εxodus, NetGuard et RethinkDNS côte à côte : ce que chacun montre, bloque et coûte, et quand un autre convient mieux."
wide: true
---

Six outils open source montrent ce que font les applis d’un téléphone Android, et chacun en couvre une partie différente.
Cette page les met côte à côte. **Nous développons l’un d’eux, Datapavan : gardez-le à l’esprit en la lisant.** Ce qu’elle
dit des autres vient des pages de leurs propres créateurs et de leur code publié, lus deux fois le 23 décembre 2026, et les
liens figurent plus bas. Si une ligne est fausse ou dépassée, [dites-le-nous](https://github.com/visadahyu/datapavan/issues),
et nous la corrigerons.

## Lequel choisir

- **Pour voir quelles sociétés de pistage vos applis contactent, et bloquer ces sociétés simplement :**
  TrackerControl, depuis F-Droid ou GitHub.
- **Pour examiner le trafic lui-même,** connexion par connexion, ou l’enregistrer pour l’étudier : PCAPdroid.
- **Pour vous renseigner sur une appli avant de l’installer :** les rapports d’εxodus, dans votre navigateur.
- **Pour couper l’accès d’une appli à Internet :** NetGuard.
- **Pour en avoir le plus possible dans une seule appli** (DNS chiffré avec des listes de blocage, pare-feu et
  WireGuard) : RethinkDNS.
- **Pour voir à quoi chaque appli peut accéder, combien elle envoie et si une appli VPN que Datapavan connaît porte une clé
  officielle, et pour être guidé vers les paramètres qui permettent de le limiter, avec une appli qui n’a elle-même aucun
  accès à Internet :** Datapavan Basic.
- **Pour voir où se connectent vos applis pendant que votre outil de contournement continue de fonctionner à côté, en mode
  proxy :** Datapavan Advanced. Il est lui-même un VPN : un outil qui fonctionne comme VPN s’arrête donc quand vous activez
  Datapavan Advanced.

Vous pouvez en utiliser plusieurs. Une seule appli à la fois peut occuper l’emplacement VPN d’Android, mais Datapavan
Basic et les rapports d’εxodus ne l’utilisent pas.

## Là où Datapavan est en retard

Datapavan est le plus jeune des six. Ses deux éditions sont des versions préliminaires : personne en dehors du projet
n’a encore examiné leur code ni leur sécurité. Une seule personne le maintient. Il n’est pour l’instant ni sur Google
Play ni sur F-Droid. Il n’est testé que sur des téléphones Samsung et sur des émulateurs Android. Datapavan Advanced
0.2.2 corrige cinq faiblesses de la version 0.2.1, certaines pas entièrement : si vous avez cette version, veuillez
faire la mise à jour. [Le journal des modifications](https://github.com/visadahyu/datapavan/blob/main/CHANGELOG.md) dit,
sous « Security », ce qui reste ouvert. Depuis, nous avons trouvé deux défauts que la version 0.2.2 a encore, décrits au
même endroit sous « Known » : quand son VPN est rétabli, par exemple lorsque vous en excluez une appli, une partie de ce
que les applis téléchargent à ce moment-là peut passer hors du VPN, et un tel téléchargement peut rester bloqué pour de
bon. La prochaine version corrige les deux. Datapavan Advanced bloque les hôtes des traceurs connus et rien d’autre :
pas de blocage par appli, et pas de listes personnalisées. Si c’est ce qu’il vous faut, prenez l’un des autres.

## Côte à côte

| | Datapavan Basic | Datapavan Advanced | TrackerControl | PCAPdroid | εxodus | NetGuard | RethinkDNS |
|---|---|---|---|---|---|---|---|
| Cherche les traceurs dans le code des applis | Sur le téléphone | Sur le téléphone | Sur le téléphone | Non | Sur son serveur ; l’appli récupère les rapports | Non | Non |
| Montre combien chaque appli a envoyé | Oui, d’après le décompte d’Android | Oui | Non | Oui, pendant qu’il capture | Non | Oui, si vous l’activez | Oui |
| Montre où se connecte chaque appli | Non | Oui | Oui, les sociétés de pistage ; tous les hôtes si vous activez le journal | Oui, pendant qu’il capture | Non | Oui, si vous l’activez ; le journal complet est payant | Oui |
| Bloque | Non | Les traceurs connus, si vous l’activez | Les traceurs, d’après des listes, ou tout l’accès d’une appli à Internet ; il bloque moins dans la version de Google Play | Payant : par appli, domaine ou adresse, et les hôtes malveillants | Non | Par appli ; par adresse, payant ; d’après une liste d’hôtes, sauf dans la version de Google Play | Par appli, domaine ou adresse, et d’après des listes ; dans la version de Google Play, les listes seulement par son serveur DNS |
| Déchiffre le trafic | Jamais | Jamais | Non | Oui, avec un module complémentaire et un certificat ; pour la plupart des applis, seulement avec root | Non | Non | Non décrit |
| Vérifie qu’une appli VPN est authentique | Oui, les applis qu’il connaît | Oui, les applis qu’il connaît | Non | Non | Non | Non | Non |
| Occupe l’emplacement VPN d’Android | Non | Oui | Oui | Oui, mais pas avec root | Non | Oui | Oui |
| Fonctionne à côté d’un autre outil VPN ou proxy | Oui | Un outil en mode proxy ; ou son propre WireGuard | Son propre WireGuard, ou un proxy SOCKS5 pour le TCP | Avec root ; sans root, un proxy SOCKS5 pour le TCP | Oui | Un proxy SOCKS5 pour le TCP | Son propre WireGuard, plusieurs à la fois ; proxys SOCKS5 et HTTP |
| A l’autorisation d’accéder à Internet | Non | Oui | Oui | Oui | Oui | Oui | Oui |
| Ce qu’il envoie de lui-même, par défaut | Rien | Les noms que recherchent vos applis, chiffrés chaque fois qu’une méthode chiffrée répond, à des serveurs DNS que vous pouvez changer ; et à chaque démarrage de son VPN, une demande de clé, qui montre à l’un de ces serveurs votre adresse, mais aucun nom | Rien sur vos applis ; il récupère sa liste de traceurs | Rien | La liste de vos applis installées, après votre accord | Rien sur vos applis | Les noms que recherchent vos applis, chiffrés, à des serveurs DNS que vous pouvez changer ; ses réglages mentionnent d’autres envois |
| Garde un historique sur le téléphone | De ce que vous avez changé, jamais des connexions | De ce que vous avez changé ; des connexions seulement si vous l’activez | Des traceurs contactés, jusqu’à ce que vous l’effaciez | Seulement ce que vous enregistrez | Les derniers rapports | Si vous l’activez | Oui, sept jours, sauf si vous changez cette durée |
| A besoin de root | Non | Non | Non | Non ; il en fait plus avec root | Non | Non | Non |
| Prix | Gratuit | Gratuit | Gratuit | Gratuit ; le pare-feu, la détection de logiciels malveillants et un format de fichier sont payants | Gratuit | Gratuit ; le journal complet, les règles par adresse et d’autres suppléments sont payants | Gratuit ; son propre service VPN est payant |
| Licence | Apache 2.0 | Apache 2.0 | GPL 3 | GPL 3 ou ultérieure | GPL 3 | GPL 3 ou ultérieure | Apache 2.0 |
| Où l’obtenir | Son site, GitHub | Son site, GitHub | F-Droid, IzzyOnDroid, GitHub ; version réduite sur Google Play | Google Play, F-Droid, GitHub | Google Play, F-Droid, GitHub ; les rapports sur le web | GitHub, F-Droid ; version réduite sur Google Play | F-Droid, GitHub, son site ; version réduite sur Google Play |
| Version d’Android la plus ancienne | 10 | 10 | 6 | 6 | 7 | 6 | 6 |
| Première version | 2026 | 2026 | 2019 | 2019 | 2018 | 2015 | 2020 |
| Examen de sécurité par d’autres | Aucun pour l’instant | Aucun pour l’instant | Aucun trouvé | Aucun trouvé | Aucun trouvé | Aucun trouvé | Aucun pour l’instant, selon sa FAQ |
| Version lue | 0.2.2 | 0.2.2 | 2026.11.01 | 2.0.5 | 3.4.1 | 2.337 | 0.5.8 |

« Par défaut » signifie avec les réglages qu’il a juste après son installation. « Aucun trouvé » signifie que nous n’en avons
trouvé aucun mentionné sur les pages du créateur lui-même, et non qu’il n’y en a pas. Deux autres applis vérifient les clés
de signature et guère plus : [Verified Apps](https://github.com/privacyguides/verified-apps-android) et
[AppVerifier](https://github.com/soupslurpr/AppVerifier) ; les certificats que Datapavan connaît sont [sur une page à
part](../genuine-vpn/).

## Les autres, un par un

**TrackerControl** cherche les traceurs connus dans le code de vos applis et montre quelles sociétés de pistage chacune
contacte, et dans quels pays. La version de Google Play, TrackerControl Slim, analyse autant de choses mais ne bloque que ce
qu’une seule liste, celle de DuckDuckGo, indique comme pouvant être bloqué sans risque : prenez donc la version de F-Droid ou
de GitHub. Par choix de conception, il ne déchiffre pas le trafic.
([Code source et README](https://github.com/TrackerControl/tracker-control-android),
[F-Droid](https://f-droid.org/en/packages/net.kollnig.missioncontrol.fdroid/))

**PCAPdroid** est celui qui en montre le plus sur une connexion donnée, et il peut enregistrer le trafic dans un fichier que
lisent des outils comme Wireshark. C’est le seul des six qui propose de déchiffrer le trafic, pour les personnes qui testent
des applis : il faut un module complémentaire et un certificat, et, pour la plupart des applis, un téléphone rooté. Avec
root, il fonctionne aussi à côté d’un autre VPN.
([README](https://github.com/emanuele-f/PCAPdroid), [guide de l’utilisateur](https://emanuele-f.github.io/PCAPdroid/))

**εxodus** est le site web d’une organisation à but non lucratif qui lit le code des applis sur son propre serveur et
publie ce qu’elle trouve. TrackerControl et Datapavan utilisent tous deux sa liste de traceurs. Son appli Android ne
lit aucun code sur le téléphone : après votre accord, elle envoie la liste de vos applis installées au serveur et
affiche les rapports qui existent, parfois sur une autre version que la vôtre.
([Rapports](https://reports.exodus-privacy.eu.org/), [l’appli](https://github.com/Exodus-Privacy/exodus-android-app))

**NetGuard** est le plus ancien : un pare-feu pour chaque appli, avec des règles qui peuvent dépendre du Wi-Fi, des
données mobiles et de l’écran, allumé ou non. Bloquer une appli est gratuit. Sa liste d’hôtes bloqués est absente de
la version de Google Play.
([README](https://github.com/M66B/NetGuard), [FAQ](https://github.com/M66B/NetGuard/blob/master/FAQ.md))

**RethinkDNS** est celui qui en fait le plus dans une seule appli : DNS chiffré, listes de blocage, pare-feu pour les
applis, les domaines et les adresses, et plusieurs tunnels WireGuard à la fois. La version de Google Play n’a pas de
listes de blocage sur le téléphone. Ses réglages ont des interrupteurs pour les autres choses qu’il demande à des
serveurs, comme les icônes des sites et qui gère une adresse.
([README](https://github.com/celzero/rethink-app), [FAQ](https://rethinkdns.com/faq))

Il existe d’autres bons outils. Cette page s’en tient à ceux qui sont open source et qui montrent ce que font vos
applis ; [la page d’accueil](../) compare par type d’outil, avec entre autres App Tracking Protection de DuckDuckGo et
AdGuard.
