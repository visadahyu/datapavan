---
title: "Les applis Facebook, Instagram et Yandex ont relié la navigation web aux utilisateurs par un canal local"
date: 2025-06-03
categories: ["data"]
params:
  head: "Meta et Yandex : navigation web reliée aux utilisateurs"
  source: "Local Mess researchers (IMDEA Networks, KU Leuven, Radboud University)"
  link: "https://localmess.github.io/"
  source2: "Privacy International"
  link2: "https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model"
  what: "Des chercheurs ont découvert que des scripts de Meta et de Yandex sur des sites web transmettaient des identifiants aux applis Android de ces entreprises par les ports locaux du téléphone lui-même, reliant les visites web à l’utilisateur, même en mode navigation privée. Les deux ont arrêté après la révélation en juin 2025, disent les chercheurs."
  why: "Aucune autorisation Android n’était nécessaire : rien dans les écrans d’autorisations du téléphone ne montrait donc ce lien."
  disputed: "Meta a dit discuter avec Google d’un possible malentendu sur la manière dont s’appliquent les règles de Google ; elle n’a pas donné d’autre explication. Aucune réponse publique de Yandex n’a été trouvée dans les sources lues."
---

## Contexte

Les sites web intègrent souvent des scripts de pistage de grandes entreprises, comme Meta Pixel et Yandex Metrica, pour mesurer les visites et les publicités. À eux seuls, ces scripts voient un navigateur, pas une personne connue : le cookie _fbp de Meta, par exemple, est différent sur chaque site. Android permet à toute appli ayant accès à internet d’écouter sur « localhost », l’adresse réseau interne du téléphone, et les navigateurs du même téléphone peuvent l’atteindre sans demander à l’utilisateur.

## Ce qui s’est passé

Le 3 juin 2025, des chercheurs de l’IMDEA Networks, de la KU Leuven et de l’université Radboud ont publié « Local Mess ». Ils ont constaté que les applis Facebook et Instagram de Meta et plusieurs applis de Yandex, dont Maps, Navigator, Browser et Search, écoutaient silencieusement sur des ports locaux fixes. Quand l’utilisateur visitait ensuite, dans un navigateur mobile, un site web doté de Meta Pixel ou de Yandex Metrica, le script transmettait des identifiants à l’appli par ces ports.

Dans le cas de Meta, le Pixel envoyait le cookie _fbp à l’appli Facebook ou Instagram, qui l’envoyait à Meta avec les identifiants persistants de l’utilisateur, reliant la visite web à un compte connecté. Dans le cas de Yandex, l’appli renvoyait au script l’identifiant publicitaire Android du téléphone et d’autres identifiants, que le script envoyait aux serveurs de Yandex. Les chercheurs font remonter l’usage de cette méthode par Yandex à 2017 et par Meta à septembre 2024.

Leur exploration des 100 000 sites web les plus visités a trouvé Meta Pixel envoyant des données à localhost sur environ 15 700 sites visités depuis l’Europe et 17 200 depuis les États-Unis, et Yandex Metrica sur environ 1 300. Sur la plupart de ces sites, cela se produisait même sans acceptation des cookies. Les chercheurs ont aussi montré que, comme la méthode de Yandex utilisait de simples requêtes web, toute autre appli écoutant sur les mêmes ports pouvait lire les sites visités par l’utilisateur ; ils n’ont trouvé aucune autre appli le faisant.

Le jour de la publication, les chercheurs ont écrit que le script Pixel de Meta avait cessé d’envoyer des données à localhost et que son code avait été presque entièrement supprimé, et que Yandex avait aussi arrêté. Leur article évalué par des pairs a été accepté au 35e USENIX Security Symposium, en 2026.

## Qui est concerné

Les utilisateurs d’Android qui avaient installé les applis Facebook, Instagram ou les applis Yandex citées et qui ont visité des sites web contenant ces scripts. Les chercheurs disent que la méthode fonctionnait même quand l’utilisateur n’était pas connecté dans le navigateur, utilisait la navigation privée ou effaçait ses cookies. Lors de leurs tests, Chrome et Edge étaient touchés par les deux méthodes, Firefox par celle de Yandex, DuckDuckGo de façon minime, et Brave par aucune. Ils n’ont trouvé aucune preuve de cela sur iOS, tout en disant que c’est techniquement possible.

## Ce que l’on peut faire

Les chercheurs disent que les contrôles d’autorisations d’Android, la navigation privée, la réinitialisation de l’identifiant publicitaire et l’effacement des cookies n’arrêtent pas cette méthode. Les correctifs sont venus des éditeurs de navigateurs après la divulgation des chercheurs : Chrome 137, publié le 26 mai 2025, bloque les ports et la technique utilisée par Meta, d’abord pour une partie des utilisateurs ; Firefox 139 bloque les ports ; DuckDuckGo a modifié sa liste de blocage ; Brave demandait déjà le consentement avant tout accès à localhost. Utiliser un navigateur à jour doté de ces protections est la mesure que décrivent les sources.

## Ce qui est contesté ou inconnu

Meta a engagé des discussions avec Google « pour régler un possible malentendu sur l’application de leurs règles », rapporte Privacy International, et a retiré le code le jour de la publication de la recherche sans donner d’explication. Aucune réponse publique de Yandex n’a été trouvée dans les sources lues. Les chercheurs disent que Meta et Yandex n’ont publié aucune documentation sur la méthode, et que Meta n’a donné aucune explication aux développeurs qui l’ont interrogée à ce sujet sur ses forums en 2024. On ne sait pas pourquoi Meta a arrêté le jour de la publication.

## Sources

- Chercheurs de Local Mess (IMDEA Networks, KU Leuven, Radboud University), [Disclosure: Covert Web-to-App Tracking via Localhost on Android](https://localmess.github.io/), 3 juin 2025, avec des mises à jour ultérieures.
- Privacy International, [Meta and Yandex break security to save their business model](https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model), 16 juillet 2025.
