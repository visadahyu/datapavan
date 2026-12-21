---
title: "Pixnapping : une appli Android sans aucune autorisation pouvait lire l’écran d’autres applis"
date: 2025-10-13
categories: ["flaws"]
params:
  source: "Pixnapping researchers"
  link: "https://www.pixnapping.com/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/"
  what: "Des chercheurs universitaires ont montré qu’une appli malveillante sans aucune autorisation peut reconstituer ce qu’affichent d’autres applis, pixel par pixel, y compris des codes à deux facteurs, sur les téléphones Pixel 6 à 9 et Galaxy S25. Le correctif de Google de septembre 2025 a été contourné, et un autre correctif était prévu."
  why: "Cette technique ne nécessite aucune autorisation : une liste d’autorisations ne la révélerait donc pas. Les chercheurs disent ne pas savoir si de vraies attaques l’utilisent."
  disputed: "Google a dit à The Register, selon les chercheurs, qu’il publierait un correctif supplémentaire dans le bulletin de sécurité Android de décembre 2025. On ne sait pas si de vraies attaques utilisent la technique."
---

## Contexte

Sous Android, une appli n’est pas censée voir ce que d’autres applis affichent à l’écran, sauf si l’utilisateur l’y autorise, par exemple en accordant l’enregistrement de l’écran. Un canal auxiliaire est un moyen indirect de découvrir des secrets, comme mesurer la durée d’une opération. Les chercheurs à l’origine de Pixnapping avaient auparavant découvert GPU.zip, un canal auxiliaire dans le matériel graphique qui laisse fuiter des informations sur ce qui est dessiné.

## Ce qui s’est passé

Des chercheurs de l’université de Californie à Berkeley, de l’université de Washington, de l’université de Californie à San Diego et de l’université Carnegie Mellon ont publié Pixnapping le 13 octobre 2025, avec un article pour l’ACM Conference on Computer and Communications Security du même mois. Il s’agit d’une catégorie d’attaques qui permet à une appli Android malveillante de lire en secret ce qu’affichent d’autres applis ou sites web.

L’appli malveillante ouvre l’appli cible, par exemple Google Authenticator, pour que son contenu soit dessiné ; place des fenêtres semi-transparentes au-dessus de pixels choisis et leur applique la fonction de flou des fenêtres d’Android ; et mesure le temps de dessin via le canal auxiliaire GPU.zip pour connaître la couleur de chaque pixel, un par un. La reconnaissance de texte appliquée aux pixels récupérés reconstitue ensuite le contenu, comme si l’appli avait fait une capture d’écran qu’elle n’aurait pas dû pouvoir faire. L’article des chercheurs chiffre la fuite à 0,6 à 2,1 pixels par seconde, assez pour voler les codes de double authentification de Google Authenticator en moins de 30 secondes tout en cachant l’attaque à l’utilisateur. Les chercheurs ont récupéré des données de Gmail et des comptes Google dans le navigateur, ainsi que de Signal, Google Authenticator, Venmo et Google Maps.

Les chercheurs ont prévenu Google le 24 février 2025. Google a classé la faille comme de gravité élevée et lui a attribué l’identifiant CVE-2025-48561. Son correctif du bulletin de sécurité Android de septembre 2025 a limité le nombre d’activités qu’une appli peut flouter, mais les chercheurs ont trouvé un moyen de le contourner, que Google a aussi classé comme de gravité élevée. Un porte-parole de Google a dit à The Register que le correctif de septembre « atténue partiellement » le problème et qu’un correctif supplémentaire viendrait dans le bulletin de décembre 2025. Par ailleurs, les chercheurs ont trouvé un moyen pour une appli de savoir quelles autres applis sont installées, que Google a classé comme de faible gravité et clos avec la mention « Won't fix (Infeasible) ».

## Qui est concerné

Les chercheurs ont démontré l’attaque sur les Google Pixel 6, 7, 8 et 9 et le Samsung Galaxy S25, sous Android 13 à 16. Ils n’ont pas confirmé si les appareils d’autres fabricants sont touchés, mais disent que les mécanismes sur lesquels elle repose sont typiquement disponibles sur tous les appareils Android. N’importe quelle appli peut la mener, même une appli sans aucune autorisation. Tout ce qui est visible à l’écran de l’appli cible peut être volé ; les secrets stockés mais jamais affichés ne le peuvent pas.

## Ce que l’on peut faire

Le conseil des chercheurs aux utilisateurs est d’installer les correctifs de sécurité Android dès qu’ils sont disponibles. Ils ne connaissent aucun moyen pour les développeurs d’applis de protéger leurs utilisateurs.

## Ce qui est contesté ou inconnu

On ne sait pas si Pixnapping est utilisé dans de vraies attaques ; Google a dit à The Register n’avoir vu aucune preuve d’exploitation dans la nature. En octobre 2025, aucun fabricant de puces graphiques ne s’était engagé à corriger le canal auxiliaire GPU.zip. L’un des chercheurs a dit à The Register que Google travaillait encore à des correctifs complets et que les chercheurs n’en connaissaient pas l’état d’avancement. Le bulletin de sécurité Android de Google de décembre 2025, lu pour cet article, ne mentionne pas CVE-2025-48561, si bien que les sources lues ne montrent pas sous quel identifiant le correctif supplémentaire a été publié ni s’il bloque l’attaque.

## Sources

- Chercheurs de Pixnapping, [Pixnapping Attack](https://www.pixnapping.com/), dernière mise à jour le 13 octobre 2025.
- Alan Wang et al., [Pixnapping: Bringing Pixel Stealing out of the Stone Age](https://www.pixnapping.com/pixnapping.pdf), l’article des chercheurs pour ACM CCS 2025.
- BleepingComputer, [article sur l’attaque Pixnapping](https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/), octobre 2025.
- The Register, [Android Pixnapping attack can capture app data like 2FA info](https://www.theregister.com/2025/10/13/android_pixnapping_attack_captures_2fa_codes/), 13 octobre 2025.
- Android, [Android Security Bulletin, December 2025](https://source.android.com/docs/security/bulletin/2025-12-01), publié le 1er décembre 2025.
