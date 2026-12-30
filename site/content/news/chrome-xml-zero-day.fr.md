---
title: "Google corrige une faille de Chrome déjà exploitée dans des attaques, dans la version 157.0.8103.50"
date: 2026-11-09
categories: ["flaws"]
params:
  head: "Chrome 157.0.8103.50 corrige une faille déjà exploitée"
  source: "Google Chrome Releases"
  link: "https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html"
  source2: "SOCRadar"
  link2: "https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/"
  what: "Google a dit savoir qu’un exploit circule pour CVE-2026-125350, une faille de type use-after-free dans le traitement XML de Chrome, et l’a corrigée le 9 novembre dans Chrome 157.0.8103.50, y compris dans Chrome pour Android. L’agence américaine CISA l’a ajoutée à sa liste de failles exploitées le 10 novembre."
  why: "Les autres navigateurs fondés sur Chromium contiennent le code vulnérable tant que leurs propres éditeurs n’ont pas livré la correction."
  disputed: "Google n’a pas dit qui a été attaqué ni comment l’exploit est délivré, et peut garder les détails du bogue confidentiels jusqu’à ce que la plupart des utilisateurs aient fait la mise à jour."
---

## Contexte

Une faille zero-day est une faille que des attaquants exploitent avant qu’un correctif soit disponible. Chrome, comme d’autres navigateurs, traite des documents XML et peut les transformer avec des feuilles de style XSLT. Un use-after-free est un bug de mémoire : le programme continue d’utiliser une zone de mémoire après l’avoir libérée, ce qui peut permettre à un attaquant qui contrôle ce qui remplit cette mémoire de corrompre l’état du navigateur, comme l’explique SOCRadar.

## Ce qui s’est passé

Le lundi 9 novembre 2026, Google a mis à jour le canal stable de Chrome vers la version 157.0.8103.50/.51 pour Windows et Mac et 157.0.8103.50 pour Linux, avec neuf correctifs de sécurité. L’un d’eux, CVE-2026-125350, est classé « élevé » et décrit seulement comme un « use after free in XML ». Google a écrit : « Google sait qu’un exploit pour CVE-2026-125350 existe dans la nature. » Selon la note de version, la faille a été signalée par deux parties, la seconde de façon anonyme le 6 novembre.

Le même jour, Google a publié Chrome 157.0.8103.50 pour Android, déployé sur Google Play dans les jours suivants ; Google indique que les versions Android contiennent les mêmes correctifs de sécurité que les versions de bureau correspondantes, sauf mention contraire.

SOCRadar, une entreprise de renseignement sur les menaces, a rapporté le 11 novembre que l’Agence américaine de cybersécurité et de sécurité des infrastructures (CISA) avait ajouté la faille à son catalogue des vulnérabilités exploitées connues le 10 novembre, avec le 24 novembre comme date limite pour que les agences civiles fédérales américaines la corrigent. Il l’a qualifiée de huitième zero-day de Chrome exploité en 2026. En lisant le correctif public de Chromium, SOCRadar attribue le bug à la copie de libxslt intégrée à Chrome, la bibliothèque qui applique les feuilles de style XSLT ; Google n’a pas confirmé cette lecture.

## Qui est concerné

Chrome avant 157.0.8103.50 sous Android, Windows, Mac et Linux, et avant 156.0.8078.96 sur le canal Extended Stable pour Windows et Mac. SOCRadar note que les premières versions de Chrome 157, publiées le 3 novembre sous les numéros 157.0.8103.38/.39, sont toujours vulnérables. Tout navigateur basé sur Chromium contient le code vulnérable jusqu’à ce que son éditeur livre le correctif : SOCRadar rapporte que Vivaldi a livré des mises à jour pour ordinateur et pour Android datées du 10 novembre, tandis que Microsoft, Brave et Opera n’avaient alors relié publiquement aucune version à cette faille.

## Ce que l’on peut faire

Mettez Chrome à jour vers la version 157.0.8103.50 ou ultérieure ; sous Android, via Google Play. SOCRadar note que Chrome télécharge les mises à jour en arrière-plan, mais que le correctif ne prend effet qu’après le redémarrage du navigateur. Les personnes qui utilisent un autre navigateur basé sur Chromium devraient consulter les notes de version de l’éditeur de ce navigateur plutôt que de supposer qu’une version récente inclut le correctif.

## Ce qui est contesté ou inconnu

Google n’a nommé ni les attaquants, ni leurs cibles, ni l’ampleur des attaques, et n’a pas expliqué comment l’exploit est diffusé. SOCRadar dit qu’un contenu web piégé est la voie la plus probable, mais qualifie cela de déduction, et note que Google n’a pas dit si les attaques combinaient cette faille avec une seconde pour s’échapper du bac à sable (sandbox) de Chrome. Google indique que l’accès aux détails du bug peut rester restreint jusqu’à ce que la plupart des utilisateurs aient fait la mise à jour, et plus longtemps si le bug se trouve dans une bibliothèque tierce que d’autres projets utilisent et n’ont pas encore corrigée ; SOCRadar a rapporté qu’aucun correctif de la bibliothèque libxslt d’origine n’avait été publié au 11 novembre. Il n’est pas confirmé que d’autres logiciels intégrant libxslt présentent la même faille.

## Sources

- Google Chrome Releases, [Stable Channel Update for Desktop](https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html), 9 novembre 2026.
- SOCRadar, [CVE-2026-125350: Google Fixes Exploited Chrome XML Zero-Day](https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/), 11 novembre 2026.
- Google Chrome Releases, [Chrome for Android Update](https://chromereleases.googleblog.com/2026/11/chrome-for-android-update_01533302390.html), 9 novembre 2026.
