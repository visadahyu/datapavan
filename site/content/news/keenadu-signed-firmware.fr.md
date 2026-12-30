---
title: "La porte dérobée Keenadu trouvée dans un firmware de tablettes Android à signature valide"
date: 2026-02-17
categories: ["malware"]
params:
  head: "Keenadu : porte dérobée dans un firmware signé de tablettes"
  source: "Kaspersky Securelist"
  link: "https://securelist.com/keenadu-android-backdoor/118913/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/"
  what: "Kaspersky a trouvé une porte dérobée intégrée au firmware de tablettes Alldocube et d’autres tablettes non nommées, dans des images à signature valide et certaines mises à jour sans fil. Elle donne le contrôle à distance et sert surtout à la fraude publicitaire. Kaspersky a compté 13 715 utilisateurs qui l’ont rencontrée, elle ou ses modules."
  why: "Une signature valide ne voulait pas dire que le firmware était sain : les chercheurs pensent que le code a été ajouté pendant sa fabrication."
  disputed: "Alldocube a auparavant reconnu un logiciel malveillant dans un modèle, puis a publié un firmware que Kaspersky a jugé sain. Google dit que les applis concernées sur Play ont été retirées et que Play Protect bloque les versions connues."
---

## Contexte

Le firmware Android, le logiciel livré avec un appareil, est signé par son fabricant afin que l’appareil n’accepte que des mises à jour authentiques. En avril 2025, Kaspersky avait signalé une version de la porte dérobée Triada cachée dans le firmware d’appareils Android contrefaits. En cherchant des menaces similaires, ses chercheurs en ont trouvé une nouvelle, qu’ils ont nommée Keenadu.

## Ce qui s’est passé

Le 17 février 2026, Securelist, de Kaspersky, a publié son analyse. Keenadu se loge dans libandroid_runtime.so, une bibliothèque centrale d’Android, et de là charge une copie de lui-même dans chaque appli qui démarre sur l’appareil. C’est un chargeur en plusieurs étapes qui donne à ses opérateurs un contrôle à distance sans restriction. Dans plusieurs cas, le firmware infecté est arrivé sous forme de mise à jour sans fil (OTA).

Kaspersky a confirmé la porte dérobée dans le firmware public de tablettes Alldocube, après que des utilisateurs eurent signalé des requêtes réseau suspectes. Sur l’iPlay 50 mini Pro, le firmware daté du 18 août 2023 et toutes les versions ultérieures qu’il a vérifiées étaient infectés, y compris celles publiées après la déclaration publique d’Alldocube sur un logiciel malveillant dans un modèle. Toutes les images portaient des signatures numériques valides. Kaspersky fait valoir que compromettre un serveur de mise à jour n’aurait pas suffi, car un attaquant aurait aussi eu besoin des clés privées de signature ; il conclut que le code a très probablement été ajouté pendant la compilation du firmware, par une bibliothèque malveillante placée dans le code source du firmware sous un nom conçu pour ressembler à un composant de MediaTek. Il parle d’une attaque de la chaîne d’approvisionnement et dit que les fabricants ne le savaient peut-être pas.

Les charges utiles obtenues par Kaspersky détournent le moteur de recherche du navigateur et envoient aux attaquants les recherches saisies dans la barre d’adresse de Chrome, gagnent de l’argent grâce à des installations d’applis, et cliquent en secret sur des publicités. Keenadu a aussi été trouvé intégré à des applis système de certains appareils, dont un service de reconnaissance faciale et un lanceur ; dans d’autres applis ; et, sous forme de module de clics, dans des applis de caméras connectées sur Google Play téléchargées plus de 300 000 fois. Kaspersky a trouvé un lien entre Keenadu et le botnet BADBOX, qui téléchargeait le chargeur de Keenadu, tout en estimant qu’il s’agit de deux botnets distincts. Il a aussi confirmé des liens entre BADBOX, Triada et Vo1d, mais dit que ces liens ne montrent pas à eux seuls que Keenadu et Triada sont directement liés.

## Qui est concerné

Les propriétaires de tablettes au firmware infecté : Kaspersky a trouvé la porte dérobée dans des appareils Alldocube et, d’après ses données, dans des tablettes d’autres fabricants, qu’il a prévenus mais qu’il ne nomme pas. Il a compté 13 715 utilisateurs dans le monde ayant rencontré Keenadu ou ses modules, la plupart en Russie, au Japon, en Allemagne, au Brésil et aux Pays-Bas. Des utilisateurs se sont plaints de publicités envahissantes et de sons inexpliqués sur les tablettes infectées.

## Ce que l’on peut faire

Kaspersky dit que la bibliothèque infectée ne peut pas être supprimée avec les outils normaux d’Android sans empêcher l’appareil de démarrer. Il conseille de vérifier s’il existe une mise à jour de firmware, car une version saine peut déjà être disponible, puis d’analyser l’appareil avec un produit de sécurité fiable ; d’installer soi-même un firmware sain si le fabricant n’en propose pas, en sachant que cela peut rendre l’appareil inutilisable ; et de cesser d’utiliser l’appareil jusqu’au remplacement du firmware. Si une appli système est infectée, il suggère de passer à une appli alternative ou d’éviter cette fonction. Une appli infectée installée par l’utilisateur peut tout simplement être désinstallée.

## Ce qui est contesté ou inconnu

Alldocube avait auparavant reconnu la présence d’un logiciel malveillant dans l’un de ses modèles de tablette, sans dire lequel ni comment. Il a ensuite publié un nouveau firmware et demandé à Kaspersky de le vérifier, et Kaspersky a confirmé que ces versions n’étaient pas infectées. Kaspersky a signalé à Google les applis Play infectées, et Google a supprimé le logiciel malveillant. Kaspersky dit que Keenadu sert pour l’instant surtout à la fraude publicitaire, mais n’exclut pas qu’il soit utilisé plus tard pour voler des identifiants. Les noms des autres fabricants concernés ne sont pas connus.

## Sources

- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17 février 2026.
- BleepingComputer, [article sur la porte dérobée Keenadu dans le firmware Android et des applis de Google Play](https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/), février 2026.
