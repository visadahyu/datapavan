---
title: "Qu’envoient les applis de mon téléphone, et à qui ?"
description: "Comment voir sur Android, sans root, combien chaque appli envoie, où elle se connecte et quels traceurs elle contient, et ce qu’aucun outil ne peut vous dire."
---

Sur un téléphone Android ordinaire, sans root, vous pouvez savoir trois choses sur une appli : combien elle envoie, où
elle se connecte et quels traceurs connus se trouvent dans son code. Ce que vous ne pouvez généralement pas voir,
c’est le contenu. Presque tout ce qu’une appli envoie est chiffré, et cela vous protège aussi.

Cette page dit comment voir chacune des trois, avec Android seul, avec Datapavan ou avec d’autres outils, et ce que
signifient les réponses. Vérifié le 23 décembre 2026. Si quelque chose ici est faux ou dépassé,
[dites-le-nous](https://github.com/visadahyu/datapavan/issues).

## Combien : votre téléphone compte déjà

Android compte ce que chaque appli utilise en données mobiles et en Wi-Fi. Dans les paramètres, ouvrez la page de l’appli et
cherchez sa consommation de données ; le nom exact dépend du fabricant du téléphone. Vous y voyez une seule quantité et la
part utilisée en arrière-plan, mais pas séparément ce qui a été envoyé et ce qui a été reçu.

[Datapavan Basic](../) lit le même décompte, une fois que vous lui avez donné l’accès aux données d’utilisation, et
montre ce que chaque appli a **envoyé** et ce qu’elle a reçu au cours des 7 ou 30 derniers jours. Il peut aussi
vérifier une seule activité : il lit le décompte, vous utilisez l’appli, et il le lit à nouveau.

Ce décompte a une lacune : un fichier que le service de téléchargement d’Android récupère pour une appli, et les
notifications qui arrivent par le service push du téléphone, peuvent être comptés au nom d’une appli du système plutôt
que de l’appli concernée.

Un grand nombre ne prouve rien. Une sauvegarde de photos envoie beaucoup parce que vous le lui avez demandé. Les cas
suivants méritent un second regard :

- une appli qui a beaucoup envoyé alors que vous ne faisiez que regarder ou faire défiler ;
- une appli que vous n’avez pas ouverte depuis des mois et qui envoie encore ;
- une appli dont la fonction n’a aucun besoin d’Internet.

## À qui : un VPN qui reste sur le téléphone

Android n’a aucun écran qui montre où une appli se connecte. Une autre appli peut le montrer en occupant l’emplacement
VPN du téléphone et en transmettant le trafic depuis le téléphone lui-même, sans serveur entre les deux. Datapavan
Advanced fonctionne ainsi, tout comme TrackerControl, PCAPdroid, NetGuard et RethinkDNS. [Ils diffèrent par ce qu’ils
en font](../compare/).

Vous voyez alors le nom ou l’adresse de chaque serveur, le moment où l’appli s’est connectée et, dans la plupart de
ces outils, combien de données sont passées. Trois limites :

- **Un seul VPN à la fois.** Android n’en fait tourner qu’un : votre VPN habituel est donc désactivé pendant ce temps,
  sauf si l’outil peut faire passer vos applis par lui.
- **Les applis peuvent savoir qu’un VPN est activé,** et quelques-unes refusent de fonctionner.
- **Le nom d’un serveur est un indice, pas une réponse.** Beaucoup d’entreprises louent les mêmes grands clouds, et
  une même entreprise peut faire tourner des serveurs pour de bonnes comme pour de mauvaises raisons.

## Quels traceurs : ce qu’il y a dans le code

Beaucoup d’applis contiennent du code d’entreprises de publicité et de mesure d’audience. Ce code porte des noms qu’un
outil d’analyse peut reconnaître. Datapavan Basic lit le code des applis de votre téléphone et le compare à la liste
d’[εxodus](https://exodus-privacy.eu.org/) et à une liste qui lui est propre. εxodus publie lui-même des
[rapports](https://reports.exodus-privacy.eu.org/) sur de nombreuses applis : vous pouvez donc regarder avant
d’installer.

Un traceur dans le code n’est pas un traceur en action : il peut ne jamais s’exécuter. Et un traceur renommé ou chargé
plus tard passe inaperçu. Ne rien trouver ne prouve pas qu’il n’y a rien.

## Ce qu’un outil ne peut pas vous dire

Aucun outil qui ne déchiffre pas le trafic ne peut dire « cette appli a envoyé vos contacts ». Il voit que quelque chose est
parti, combien, quand et vers où. Datapavan ne déchiffre jamais le trafic. Certains outils le peuvent, pour certaines applis,
avec des étapes supplémentaires qui affaiblissent la protection du téléphone tant qu’elles durent ; c’est un travail pour les
personnes qui testent des applis.

Vous pouvez quand même agir de l’autre côté : **retirez à une appli ce qu’elle a le droit de lire.** Une appli qui n’a jamais
été autorisée à utiliser vos contacts, votre position ou votre micro ne peut pas les lire sur ce téléphone. Cela ne couvre
pas tout. Votre adresse IP révèle toujours à peu près où vous êtes, et les personnes qui ont votre numéro peuvent partager
leurs contacts avec la même entreprise.

## Un exemple, sur notre propre téléphone

Un jour de novembre 2026, nous avons examiné pendant quelques minutes une version de l’appli d’une banque, sur le
téléphone du projet. À son ouverture, elle a lu le presse-papiers, où peut encore se trouver un mot de passe ou un
code copié. Pendant son utilisation, elle s’est connectée au serveur de la banque et aussi à deux services marketing.
Les connexions étaient chiffrées : nous ne savons donc pas ce qu’elles transportaient. [Le constat
complet](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md) dit comment cela a été mesuré
et ce qui n’a pas été vérifié.

Voilà ce qu’un tel examen peut vous apporter : non pas un secret intercepté au moment où il sort, mais une idée de qui reçoit
quelque chose de l’appli.

## Par où commencer

1. **Retirez à une appli ce dont elle n’a pas besoin :** le micro, l’appareil photo, la position, les contacts. Si
   quelque chose que vous voulez cesse alors de fonctionner, autorisez de nouveau cet accès dans les paramètres.
2. **Supprimez les applis que vous avez oubliées.** Elles peuvent encore avoir des autorisations et utiliser des
   données.
3. **Regardez combien de données les autres ont utilisées** au cours des 30 derniers jours, et commencez par le haut de la
   liste.
4. **Pour les quelques applis qui vous intriguent, regardez où elles se connectent,** pendant une journée
   d’utilisation ordinaire.
5. **Puis décidez :** gardez l’appli, coupez ses données en arrière-plan dans les paramètres, bloquez ses traceurs, ou
   utilisez plutôt son site web.
