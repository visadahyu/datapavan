---
title: "Si quelqu’un risque de parcourir votre téléphone"
description: "Ce que garde, et ne garde pas, le réglage « Ne rien garder sur ce téléphone » de Datapavan, ce qu’il ne peut pas cacher, et ce que vous pouvez faire avant que quelqu’un parcoure votre téléphone."
---

Quelqu’un risque de parcourir votre téléphone : à une frontière ou à un poste de contrôle, ou bien quelqu’un de votre
famille, votre partenaire ou votre employeur. Datapavan a un réglage pour cela, **Ne rien garder sur ce téléphone**.
Cette page dit ce qu’il garde et ce qu’il ne garde pas, ce qu’aucune appli ne peut cacher, et ce que vous pouvez faire
avant une fouille.

Elle décrit la version 0.2.2 de Datapavan Basic et de Datapavan Advanced. Si quelque chose ici est faux ou peu clair,
[dites-le-nous](https://github.com/visadahyu/datapavan/issues).

## La question

La première fois que vous ouvrez l’une ou l’autre édition, elle demande :

> Quelqu’un d’autre pourrait-il parcourir ce téléphone ? Par exemple à une frontière ou à un poste de contrôle, ou
> quelqu’un de votre famille, votre partenaire ou votre employeur.

« Oui » et « Je ne sais pas » activent « Ne rien garder sur ce téléphone » ; « Non » le laisse désactivé. « Je ne sais pas »
l’active parce que c’est l’erreur la moins risquée : le laisser désactivé par erreur laisse des choses sur le téléphone,
alors que l’activer par erreur ne coûte que quelques commodités. Avant que vous répondiez, l’écran dit ce que le réglage
change, ce qu’il coûte et ce qu’il ne peut pas cacher. Vous pouvez le changer à tout moment dans les Paramètres.
Datapavan ne lit jamais votre position, votre carte SIM ou votre langue pour deviner la réponse, et rien dans ce réglage
ne nomme un pays.

Datapavan Basic ne vérifie rien tant que vous n’avez pas répondu, afin de ne rien garder avant que vous ayez choisi.
Datapavan Basic et Datapavan Advanced ont chacun leur propre interrupteur : si vous avez les deux, répondez dans chacun.

## Ce qu’il garde, et ce qu’il ne garde pas

Le but est que rien d’utile ne soit trouvé dans Datapavan, pas que rien ne soit trouvé. Les vérifications de Datapavan
peuvent être refaites depuis le téléphone à tout moment ; avec ce réglage activé, il ne garde donc aucun historique de
ce que vous avez fait ni de ce qu’ont fait les autres applis.

**Dans les deux éditions**, quand il est activé :

- L’historique du plan, l’examen des capteurs et les résultats de la dernière vérification de vos applis restent en
  mémoire seulement. Ils disparaissent quand l’écran s’éteint ou que l’appli s’arrête. Quitter Datapavan pour changer
  quelque chose dans les paramètres d’Android les conserve, de sorte que vous pouvez encore annuler un changement
  jusqu’à ce que l’écran s’éteigne.
- Quand l’écran s’éteint, les écrans de Datapavan se ferment, et rien d’une appli que vous avez consultée ne réapparaît.
- À partir d’Android 14, il se peut qu’Android n’annonce que plus tard à une appli en arrière-plan que l’écran s’est
  éteint. Ces deux choses se produisent alors quand vous rouvrez Datapavan ou quand Android y met fin, ce
  qui peut arriver des heures plus tard.
- Datapavan disparaît de la liste des applis récentes dès que vous le quittez.
- Dans Datapavan Basic, les téléphones que vous le laissez mémoriser lors d’une vérification avec un second téléphone
  restent en mémoire seulement, et disparaissent au même moment que l’historique du plan. Activer le réglage supprime
  ceux qu’il avait mémorisés avant.
- Il est demandé aux claviers de ne pas apprendre de ce que vous tapez dans Datapavan. Certains claviers n’en tiennent
  pas compte.
- Une valeur que vous copiez, comme une empreinte ou un mot de passe, est marquée comme sensible, pour que l’aperçu du
  presse-papiers ne l’affiche pas (Android 13 et versions ultérieures).
- Aucun autre téléphone ne peut reconnaître celui-ci lors d’une vérification ultérieure avec un second téléphone.
  Quiconque vérifie ce téléphone obtient une réponse pour cette seule fois. Si vous avez auparavant laissé un
  téléphone reconnaître celui-ci, activer ce réglage y met fin, et à sa prochaine vérification, cet autre téléphone
  dit qu’il ne reconnaît pas celui-ci. La page avec les chiffres a le même aspect, que ce réglage soit activé ou non.
  Mais si quelqu’un veut que vous touchiez « Laisser l’autre téléphone reconnaître celui-ci », la page suivante dit
  que ce téléphone ne peut pas le faire. Quelqu’un qui insiste, ou qui vérifie souvent, peut donc deviner que le
  réglage est activé.

**Dans Datapavan Advanced**, en plus :

- Le journal des connexions ne garde rien, quel que soit votre choix précédent, et « Noter où se connectent les applis
  passant par votre outil, WireGuard ou un proxy » est désactivé.
- « Now », l’écran de ce que font les applis, n’affiche que ce qui s’est passé depuis le dernier allumage de l’écran,
  et seulement après que vous avez saisi le code propre à Datapavan Advanced. Un téléphone remis à quelqu’un après
  avoir été verrouillé n’affiche rien d’antérieur.
- L’endroit où votre outil de contournement a été trouvé est recherché à nouveau à chaque démarrage, si bien qu’un
  outil que vous avez désinstallé ne laisse aucune trace.
- Si vous choisissez d’en voir plus sur une appli ou un outil dans « Now », ce choix dure jusqu’à ce que l’écran
  s’éteigne, et rien n’en est enregistré.
- La notification de résumé est désactivée. Datapavan Advanced n’affiche alors une notification que pour vous dire
  quelque chose sur son VPN, comme des applis mises en attente jusqu’à ce que vous déverrouilliez le téléphone : elle
  ne nomme aucune appli ni aucun outil, et l’écran de verrouillage n’en montre que le titre. Le bloc des Réglages
  rapides indique seulement activé ou désactivé.
- La page « Les sept derniers jours » et la lettre au développeur d’une appli n’y sont pas, puisque toutes deux sont
  faites à partir de ce qui a été enregistré.
- Si vous avez choisi ce que peuvent faire les applis nouvellement installées, la liste par laquelle Datapavan
  reconnaît une nouvelle appli reste en mémoire seulement. Une appli que vous installez pendant que le VPN de
  Datapavan Advanced est désactivé compte ensuite comme une appli qui était déjà là, et votre choix pour les nouvelles
  applis ne s’y applique pas.

**Ce qu’il garde**, parce qu’il ne peut pas fonctionner sans :

- l’interrupteur lui-même, vos paramètres d’apparence et de langue, et les paquets de données, qui sont des listes
  publiques ;
- dans Datapavan Advanced : les applis que vous faites passer par votre outil de contournement et le mot de passe que
  Datapavan a créé pour lui, les applis que vous laissez hors du VPN de Datapavan, les paramètres du blocage des
  traceurs et les traceurs que vous avez autorisés, les applis auxquelles vous avez donné moins d’accès à Internet et
  ce que vous avez choisi pour les nouvelles, vos paramètres DNS, et le choix de faire passer des applis par le proxy
  propre à un réseau. Vous ne les voyez qu’après avoir saisi le code de Datapavan Advanced, et « Tout supprimer
  maintenant » les supprime. Ils sont gardés dans un seul fichier, chiffré avec une clé que garde le magasin de clés
  d’Android : une copie des fichiers du téléphone n’en montre donc rien, sauf si la personne qui l’a faite peut
  exécuter du code en tant que Datapavan Advanced sur ce téléphone ;
- dans Datapavan Advanced, vos configurations WireGuard, chiffrées avec une clé conservée dans le matériel sécurisé du
  téléphone ; cette clé ne s’ouvre que lorsque le téléphone est déverrouillé. Si Datapavan redémarre pendant que le téléphone
  est verrouillé, les applis qui passent par elles attendent que vous le déverrouilliez.
- dans Datapavan Advanced, quelques informations sur son VPN lui-même, comme le nombre de fois de suite où il est revenu
  de lui-même et, sous Android 10, combien de fois on a demandé à Android à quelle appli appartient une connexion.
  Elles ne nomment aucune appli, mais montrent quand le VPN a tourné pour la dernière fois.

## Ce qu’il ne peut pas cacher

- **Que Datapavan est installé.** Sans root, aucune appli ne peut se cacher. La liste des applis d’Android affiche
  Datapavan. Les propres relevés d’Android peuvent montrer que vous l’avez utilisé : le temps d’écran, l’utilisation de
  la batterie et des données, et les applis ouvertes récemment.
- **Que Datapavan Advanced est un VPN.** Pendant qu’il tourne, Android affiche son icône en forme de clé. Dès que vous
  l’avez laissé configurer son VPN, les paramètres VPN d’Android le nomment, même quand il est désactivé.
- **Que ce réglage est activé.** Toute personne qui a votre téléphone déverrouillé peut ouvrir les paramètres de
  Datapavan et le voir.
- **Où se connecte votre outil de contournement.** Pendant qu’il tourne, « Now » montre où il se connecte, jusqu’à ce
  que l’écran s’éteigne, pendant dix minutes après la fin de chaque connexion : ses serveurs, ses ponts et ses relais,
  et les sites qu’il joint directement pour les applis que vous faites passer par lui. Tout cela est protégé par le
  code propre à Datapavan Advanced. Quelqu’un qui obtient le code les voit, et pourrait faire bloquer un pont ou un
  serveur pour tous ceux qui l’utilisent.
- **Que Datapavan Basic a utilisé l’appareil photo.** Si vous vérifiez un autre téléphone et laissez Datapavan Basic
  lire ses codes avec l’appareil photo, Android le note et, à partir d’Android 12, l’affiche dans ses paramètres
  pendant un certain temps.

Il a aussi un petit coût : vous ne pouvez annuler un changement que jusqu’à ce que l’écran s’éteigne, chaque
vérification de vos applis relit toutes les applis, et Datapavan Advanced demande son code chaque fois que vous y
revenez. Sur un téléphone de milieu de gamme de 2019 avec environ 400 applis, en comptant celles d’Android, chaque
vérification a pris environ 15 secondes, et jusqu’à environ 20 secondes lors des premiers démarrages après une
installation ou une mise à jour. Plus il y a d’applis, plus c’est long.

Datapavan ne propose ni icône ni nom déguisés. Cela ne changerait que le lanceur d’applis : les paramètres d’Android,
les écrans de la batterie et de l’utilisation des données, les notifications et, pour Datapavan Advanced, le VPN
montreraient quand même le vrai nom, et un déguisement découvert peut paraître pire qu’une appli de sécurité ordinaire
bien en vue.

## Le code propre à Datapavan Advanced

Avec « Ne rien garder sur ce téléphone », Datapavan Advanced a son propre code, que le code de déverrouillage de votre
téléphone n’ouvre pas, pour qu’un téléphone déverrouillé sous la contrainte ne l’ouvre pas aussi. Il compte au moins
6 chiffres ou lettres, et il n’est jamais enregistré. Il se verrouille quand l’écran s’éteint et dès que vous quittez
ses écrans. Après cinq codes erronés, il faut attendre plus longtemps avant chaque essai ; rien n’est supprimé après des codes erronés.
Ce n’est volontairement ni une empreinte digitale ni un visage : il est plus facile de les obtenir de force qu’un code.
Si vous l’oubliez, « Code oublié » propose seulement de supprimer ce qu’il protège.

### Ajouter une configuration WireGuard depuis un fichier

Pour choisir un fichier, une image ou une photo, vous quittez Datapavan pour un écran d’Android. Datapavan Advanced se
verrouille quand vous le quittez, et demande son code avant d’afficher ce que vous avez choisi.

- **Pendant que vous choisissez, la liste des applis récentes peut afficher Datapavan,** avec les noms de vos fichiers
  ou l’image du code dans l’appareil photo. Si vous quittez l’écran d’Android avec le bouton d’accueil, il reste
  ouvert derrière jusqu’à ce que l’écran du téléphone s’éteigne.
- **Le sélecteur d’images d’Android peut ne couvrir qu’une partie de la page de Datapavan.** Datapavan ne se
  verrouille alors pas : il est toujours ouvert sous le sélecteur, et ne demande aucun code. Ne remettez pas le
  téléphone à quelqu’un à ce moment-là.
- **Dans deux cas, l’écran d’Android peut être encore ouvert après que le téléphone a été verrouillé puis déverrouillé
  :** sur Android 14 et versions ultérieures quand le VPN de Datapavan est désactivé, surtout si vous êtes passé
  entre-temps à une autre appli ; et quand Android a fermé Datapavan pour libérer de la mémoire. La personne qui tient
  le téléphone déverrouillé peut alors voir que vous étiez en train de choisir un fichier, ainsi que les noms de vos
  fichiers. Datapavan lui-même reste verrouillé. Revenez en arrière depuis l’écran d’Android avant de poser le
  téléphone.
- **Le fichier lui-même reste là où votre navigateur l’a enregistré, et il contient la clé privée.** Une image du code
  aussi. Une fois que le serveur de la configuration a répondu pour la première fois, et tant que vous êtes encore sur
  la page, Datapavan peut proposer de supprimer le fichier, s’il se trouve dans le stockage du téléphone lui-même.
  Avec ce réglage activé, cette proposition apparaît rarement, car quitter la page y met fin. Supprimez alors
  vous-même le fichier ou l’image. Un second téléchargement, une sauvegarde ou une copie dans un cloud reste.

## Désinstaller avant une fouille

Pour ne laisser absolument aucune trace de Datapavan, désinstallez-le avant que le téléphone soit parcouru et réinstallez-le
ensuite depuis une source de confiance. Un fichier APK laissé dans vos téléchargements serait trouvé lui aussi.

- Désinstaller Datapavan Basic supprime aussi ses paramètres. Si « Ne rien garder sur ce téléphone » est désactivé, cela
  supprime aussi l’historique du plan et l’examen des capteurs.
- Désinstaller Datapavan Advanced supprime aussi son propre code et vos configurations WireGuard. Il oublie quelles
  applis passent par votre outil et quels traceurs vous avez autorisés. Il vous faudrait tout régler à nouveau.
- Google Play garde Datapavan Basic dans la liste des applis de votre compte Google même après que vous l’avez
  désinstallé.

## L’espace privé d’Android

Sur Android 15 et versions ultérieures, là où le fabricant de votre téléphone le propose, l’espace privé d’Android
masque les applis qui y sont installées dans le lanceur d’applis, les applis récentes, les notifications et les
Paramètres tant qu’il est verrouillé
([documentation d’Android](https://source.android.com/docs/security/features/private-space)). Quelqu’un peut quand
même vous demander de l’ouvrir.

- Datapavan Basic peut y être placé, mais il ne vérifie alors que les applis de l’espace, pas les autres applis de
  votre téléphone.
- Datapavan Advanced ne s’y prête pas : les applis de l’espace s’arrêtent tant qu’il est verrouillé, et un VPN ne
  couvre que les applis de son propre espace.

## Une appli de panique, et « Tout supprimer maintenant »

Avec « Ne rien garder sur ce téléphone » activé, **« Tout supprimer maintenant »** se trouve dans le menu principal de
chaque édition et sur l’écran de verrouillage de Datapavan Advanced : un appui et une confirmation. Cela supprime tout
ce que Datapavan garde, sauf l’interrupteur, vos paramètres d’apparence et de langue, les paquets de données, le code
propre à Datapavan Advanced et l’appli de panique que vous avez connectée, pour que la personne qui détient le
téléphone ensuite ne puisse pas définir un nouveau code et regarder « Now ». Cela supprime aussi vos configurations
WireGuard et les clés qui les ouvraient. Les applis que vous faites passer par votre outil ou par une configuration
WireGuard continuent de passer ainsi jusqu’à ce que le VPN de Datapavan Advanced s’arrête, pour qu’aucune ne sorte
directement entre-temps.
Ce qu’il faut pour cela, comme le mot de passe de votre outil, reste en mémoire jusqu’à l’arrêt du VPN : désactivez le
VPN pour l’effacer aussi. Ensuite, vous choisissez à nouveau les applis.
Si Android redémarre le VPN de lui-même avant vous,
comme le fait un VPN permanent après le redémarrage du téléphone, il met toutes les applis en attente, pour qu’aucune ne
sorte directement, jusqu’à ce que vous ayez refait la configuration de Datapavan Advanced : sa première ligne le dit dès
que vous saisissez son code.

Les deux éditions répondent aussi à une **appli de panique**, comme
[Ripple](https://guardianproject.info/code/panickit/), qui peut envoyer un signal depuis un bouton ou un raccourci.
Vous la connectez vous-même, depuis l’appli de panique, et vous confirmez dans Datapavan ; rien ne la connecte à votre
place. Seule l’appli que vous avez connectée, vérifiée par son nom de paquet et son certificat de signature, peut
amener Datapavan à tout supprimer. Si « Ne rien garder sur ce téléphone » est désactivé et que vous avez choisi que le
signal supprime tout, il supprime aussi les clés par lesquelles d’autres téléphones reconnaissent celui-ci et, dans
Datapavan Basic, les téléphones qu’il a mémorisés. À sa prochaine vérification, un téléphone qui pouvait reconnaître
celui-ci dit alors qu’il ne le reconnaît pas. Datapavan Basic et Datapavan Advanced ne suppriment chacun que ce qui
leur appartient. Un signal venant de toute autre appli ne fait que verrouiller Datapavan Advanced, et ne fait rien
dans Basic. Connecter une appli de panique demande toujours d’abord le code de Datapavan Advanced, s’il y en a un.

## Supprimer devant quelqu’un

Datapavan n’a pas de second code qui supprime tout, pas de code leurre qui ouvre une appli vide, et pas de suppression
après des codes erronés. Avec ce réglage activé, il reste peu de chose à supprimer au moment d’une fouille, et une
suppression, si vous en voulez une, peut avoir lieu avant.

Certains systèmes proposent un tel code pour tout le téléphone : GrapheneOS a un code PIN de contrainte qui efface le
téléphone quand on le saisit ([GrapheneOS](https://grapheneos.org/features)). Effacer un téléphone devant la personne
qui le fouille peut en soi donner lieu à des poursuites : en 2025, un voyageur dont le téléphone aurait été effacé de
cette façon pendant une fouille à la frontière a été inculpé en vertu d’une loi contre la destruction de biens visant à
empêcher leur saisie, et a plaidé non coupable
([Freedom of the Press Foundation](https://freedom.press/digisec/blog/protester-targeted-by-doj-over-phone-wiping-duress-passcode/)).
Datapavan ne le recommande ni ne le déconseille ; le choix vous appartient.
