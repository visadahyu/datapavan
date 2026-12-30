---
title: "Le BSI allemand avertit les propriétaires d’appareils Android infectés par Keenadu par une fenêtre pop-up envoyée par le logiciel malveillant lui-même"
date: 2026-12-16
categories: ["malware"]
params:
  head: "Keenadu : le BSI alerte les possesseurs d’Android infectés"
  source: "BSI"
  link: "https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html"
  source2: "BfDI"
  link2: "https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html"
  what: "Le BSI, l’Office fédéral de la sécurité des technologies de l’information en Allemagne, a annoncé le 16 décembre qu’il avertit pour la première fois des personnes directement sur leurs appareils infectés. Il s’agit de Keenadu, un logiciel malveillant Android préinstallé, surtout sur des tablettes bon marché de fabricants peu connus, qui peut télécharger d’autres logiciels malveillants servant à la fraude publicitaire, à la capture des recherches et à un accès complet à l’appareil. En mai, le BSI a obligé les fournisseurs d’accès à internet allemands à rediriger le trafic du logiciel malveillant vers ses propres serveurs, ce qui a coupé l’accès des attaquants. Par ce canal, le BSI a envoyé au logiciel malveillant des commandes pour qu’il affiche un avis, qui selon lui n’accède à aucune donnée de l’appareil, et il a publié le code source de cet avis. La mesure a été convenue avec le BfDI, le commissaire fédéral à la protection des données."
  why: "Le BSI dit que sa fenêtre pop-up signifie que l’appareil est infecté ; il ajoute qu’une fenêtre authentique ne demande ni de cliquer sur un lien, ni de mot de passe, ni de coordonnées bancaires, et qu’elle peut être vérifiée sur le site web du BSI lui-même. Elle ne nettoie pas l’appareil : Keenadu se trouve dans le firmware, si bien qu’une analyse antivirus ou un retour à la configuration d’usine ne suffit pas, et seule une mise à jour de firmware saine du fabricant le supprime. D’ici là, le BSI conseille de ne pas utiliser l’appareil et de changer, depuis un autre appareil, les mots de passe utilisés dessus."
  disputed: "Aucune contestation n’a été trouvée. Le BSI ne donne aucun nombre d’appareils infectés et ne nomme ni fabricant ni modèle. Il dit ne lire aucune donnée sur les appareils, mais conserve les enregistrements de leurs connexions, avec leurs adresses IP, pendant trois mois au plus."
---

## Contexte

Keenadu est une porte dérobée que Kaspersky a décrite en février 2026. Elle est intégrée au firmware de certaines tablettes Android pendant la compilation du firmware, elle est donc présente avant la vente de l’appareil, et elle permet à ses opérateurs de contrôler l’appareil à distance. L’Office fédéral de la sécurité des technologies de l’information en Allemagne (BSI) la décrit comme un logiciel malveillant Android préinstallé surtout sur des tablettes bon marché de fabricants peu connus, qui peut télécharger d’autres logiciels malveillants servant à la fraude publicitaire en ligne, à la capture des recherches et à un accès complet à l’appareil.

## Ce qui s’est passé

Le 16 décembre 2026, le BSI a annoncé qu’il informe, pour la première fois, des personnes d’une infection par un logiciel malveillant directement sur leurs appareils infectés. Le BSI redirige le trafic entre les appareils infectés et les serveurs de contrôle des attaquants vers ses propres serveurs, une technique appelée sinkholing. Il dit que, de ce fait, les attaquants ont déjà perdu l’accès au logiciel malveillant et qu’aucun autre logiciel malveillant ne peut être chargé par ce biais. Le BSI détecte les tentatives de connexion et les transmet aux fournisseurs d’accès à internet concernés, afin qu’ils préviennent leurs clients.

En outre, à partir du 16 décembre 2026, un avis s’affiche sur les appareils concernés. Le BSI dit que son affichage n’implique aucun accès aux données de l’appareil. La dpa, dans un article publié par teltarif, décrit l’avis comme un message d’avertissement rouge, affiché en allemand et en anglais. La mesure a été prise en accord avec le Commissaire fédéral à la protection des données et à la liberté d’information (BfDI) et avec le soutien de Deutsche Telekom Security.

## Qui est concerné

Les propriétaires d’appareils Android infectés par Keenadu dont le trafic atteint les serveurs du BSI par l’intermédiaire de fournisseurs d’accès à internet allemands, surtout des personnes possédant des tablettes bon marché de fabricants peu connus. Kaspersky a trouvé Keenadu dans le firmware de tablettes de plusieurs marques, dont l’iPlay 50 mini Pro d’Alldocube, et a compté 13 715 utilisateurs dans le monde ayant rencontré Keenadu ou ses modules, la plupart en Russie, au Japon, en Allemagne, au Brésil et aux Pays-Bas.

## Ce que l’on peut faire

Le BSI dit que les appareils concernés ne peuvent être nettoyés qu’en installant une mise à jour de firmware saine, et qu’il faut d’ici là cesser d’utiliser l’appareil. Il demande à toute personne qui voit l’avis de lire les étapes suivantes sur le site web du BSI lui-même. La dpa rapporte que le BSI insiste sur le fait que, Keenadu se trouvant dans le firmware, une analyse antivirus ou un retour à la configuration d’usine ne suffit pas. Sa liste de précautions comprend aussi déconnecter la tablette d’internet, n’y saisir aucun mot de passe ni aucune coordonnée bancaire, demander au fabricant si un nouveau firmware est disponible, et changer, depuis un autre appareil de confiance, les mots de passe des comptes utilisés sur la tablette, en particulier le compte Google, la messagerie et les comptes bancaires.

Kaspersky recommande de même de vérifier si une mise à jour de firmware est disponible auprès du fabricant, et de cesser d’utiliser l’appareil jusqu’au remplacement du firmware. Il avertit qu’installer soi-même un firmware peut rendre l’appareil inutilisable.

## Ce qui est contesté ou inconnu

Aucune contestation n’a été trouvée. L’annonce du BSI ne donne aucun nombre d’appareils infectés en Allemagne et ne nomme ni fabricant ni modèle. Kaspersky pense que Keenadu est entré dans le firmware par une attaque de la chaîne d’approvisionnement, si bien que les fabricants ne savaient peut-être pas que leurs appareils étaient infectés.

## Sources

- BSI, [BSI informiert Betroffene über Schadsoftware-Infektionen](https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html) (en allemand), 16 décembre 2026.
- BfDI, [brève sur la mesure du BSI contre Keenadu](https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html) (en allemand).
- BSI, [Keenadu](https://www.bsi.bund.de/DE/Themen/Verbraucherinnen-und-Verbraucher/Cyber-Sicherheitslage/Methoden-der-Cyber-Kriminalitaet/Botnetze/Steckbriefe-aktueller-Botnetze/Steckbriefe/Keenadu/keenadu_node.html), la page du BSI sur le botnet Keenadu et son avis (en allemand), consultée le 21 décembre 2026.
- dpa, via teltarif, [Tablet already infected at purchase: BSI warns with red popup](https://www.teltarif.de/en/bsi-keenadu-tablets-schadsoftware-android/news/108621.html) (traduction automatique en anglais), 16 décembre 2026.
- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17 février 2026.
