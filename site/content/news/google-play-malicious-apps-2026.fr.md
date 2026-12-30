---
title: "Google Play comptait 215 applis malveillantes, installées environ 10 millions de fois, selon Zscaler"
date: 2026-12-17
categories: ["malware"]
params:
  head: "Google Play : 215 applis malveillantes, selon Zscaler"
  source: "Zscaler ThreatLabz"
  link: "https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/"
  what: "Des chercheurs de la société de sécurité Zscaler ont trouvé sur Google Play 215 applis malveillantes, installées au total environ 10 millions de fois entre juillet 2025 et juin 2026, et les ont signalées à Google, a dit la société le 17 décembre. La plupart étaient des adwares ou des versions de la famille de logiciels malveillants Joker. Dans certains cas, les auteurs d’Anatsa, un logiciel malveillant bancaire, ont d’abord publié une appli inoffensive, puis l’ont rendue malveillante par une mise à jour. Le rapport décrit aussi des attaquants qui essaient l’IA pour écrire des logiciels malveillants, pour créer les pages web qui les proposent et pour déterminer quoi faire sur un téléphone infecté."
  why: "Une place dans la boutique officielle ne prouve pas qu’une appli est sûre, et une appli inoffensive au moment de l’installation peut changer avec une mise à jour. Le rapport ne nomme aucune des 215 applis ; il ne permet donc pas de vérifier votre propre téléphone. Ce que vous pouvez vérifier, ce sont les accès de vos applis. Le rapport compte parmi les plus risqués l’accès d’accessibilité, la lecture des notifications, les SMS, la superposition sur d’autres applis et l’installation d’autres applis."
  disputed: "Zscaler vend des produits de sécurité à des organisations, et ses chiffres sur les logiciels malveillants bloqués viennent de son propre service cloud, non de tous les téléphones Android. Aucune réponse de Google à ce rapport n’a été trouvée dans les sources. Les cas d’IA en sont à leurs débuts : le rapport lui-même parle d’expériences, et son constat sur le logiciel malveillant BTMOB repose sur un seul échantillon."
---

## Contexte

ThreatLabz est l’équipe de recherche de Zscaler. Son rapport de novembre 2025 comptait 239 applis malveillantes sur Google Play. Le nouveau rapport contient deux ensembles de chiffres différents. L’un est le décompte des applis sur Google Play, de juillet 2025 à juin 2026. L’autre est le trafic que Zscaler a bloqué pour ses clients, de septembre 2025 à août 2026.

Dans ce trafic, les logiciels malveillants Android bloqués ont reculé de 26,1 % sur un an, à près de 22 millions de transactions. L’activité liée à la fraude financière a augmenté de 176,5 %.

## Ce qui s’est passé

Sur Google Play, le rapport a trouvé :

- **Joker,** 45,1 % des menaces. Ses opérateurs publient de nombreuses applis au moyen de comptes de développeur qu’ils se sont procurés. Certaines versions contenaient un code caché qui s’empare des codes de connexion. Beaucoup d’applis Joker ont été retirées plus tôt que les années précédentes.
- **Les adwares,** 39,5 %, mais avec le plus d’installations : plus de 6 millions.
- **Des applis classées FakeApp,** avec plus de 1,4 million d’installations.
- **Anatsa,** avec environ 1 million d’installations pour relativement peu d’applis. Dans certains cas, la première version ne pouvait pas utiliser internet. Une mise à jour a ajouté cette autorisation, et l’appli pouvait alors télécharger sa partie malveillante.

Sur les 215 applis, 62,3 % étaient dans la catégorie des outils. D’autres étaient classées dans la personnalisation, la photographie et la communication.

Le rapport donne quatre exemples d’usage de l’IA :

- Un échantillon de BTMOB, un logiciel malveillant de contrôle à distance loué à des criminels, demandait à un serveur quels modèles d’IA et quels outils de contrôle d’appareils étaient disponibles. ThreatLabz y voit le signe que ses développeurs explorent l’idée.
- Gangsta RAT, diffusé en Amérique latine par des applis se faisant passer pour des services bancaires et de protection contre la fraude, semble avoir été écrit en partie avec des outils de programmation à base d’IA.
- Des centaines de pages web créées avec des outils d’IA, des faux paris aux logiciels malveillants bancaires, proposaient des applis Android à télécharger.
- PromptSpy, décrit par ESET en février 2026, envoie à Gemini, de Google, une description de l’écran et suit ses instructions pour éviter d’être fermé. ESET ne l’avait pas vu sur les appareils de ses utilisateurs et a dit qu’il pourrait ne s’agir que d’une preuve de concept. Elle n’a toutefois pas exclu un usage réel : elle a trouvé un site web qui avait probablement proposé le logiciel malveillant, et la campagne semble viser surtout des personnes en Argentine.

## Qui est concerné

Le rapport porte sur Android, aussi bien sur les applis de Google Play que sur celles installées depuis des pages web. Les États-Unis (30,4 %) et l’Inde (24,8 %) représentent ensemble plus de la moitié de l’activité malveillante observée par Zscaler, suivis du Mexique. Ces parts décrivent le trafic que voit Zscaler, et non le risque de chaque utilisateur d’Android dans un pays.

## Ce que l’on peut faire

Les conseils de Zscaler sont écrits pour des organisations. Appliqués au téléphone d’une personne, ils reviennent à ceci :

- Dans les paramètres d’Android, regarder quelles applis ont l’accès d’accessibilité, peuvent lire les notifications, se superposer à d’autres applis ou installer d’autres applis, et lesquelles ont l’autorisation SMS. La retirer quand l’appli n’en a pas besoin.
- Regarder de nouveau quand une appli déjà installée demande l’un de ces accès après une mise à jour.
- Ne pas installer d’applis à partir de liens reçus par SMS, WhatsApp ou Telegram, de publicités ou de sites web que l’on ne connaît pas.
- Se méfier d’une page qui dit quels paramètres d’Android changer après un téléchargement, et des messages sur des points de fidélité, des alertes bancaires, des remboursements ou des impôts qui poussent à agir.

ESET ajoute que Google Play Protect, activé par défaut sur les appareils dotés des services Google Play, protège contre les versions connues de PromptSpy.

## Ce qui est contesté ou inconnu

Le rapport ne dit pas si les 215 applis ont toutes été retirées. Le nombre d’installations ne montre pas combien de personnes ont subi un préjudice.

## Sources

- Zscaler ThreatLabz, [ThreatLabz 2026 Mobile Report: How AI Is Reshaping Android Malware](https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware), 17 décembre 2026.
- Help Net Security, [Cybercriminals find new ways to weaponize AI in Android malware](https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/), 24 décembre 2026.
- ESET, [PromptSpy ushers in the era of Android threats using GenAI](https://www.welivesecurity.com/en/eset-research/promptspy-ushers-in-era-android-threats-using-genai/), 19 février 2026.
- Zscaler ThreatLabz, [Industry Attacks Surge, Mobile Malware Spreads: The ThreatLabz 2025 Mobile, IoT & OT Report](https://www.zscaler.com/blogs/security-research/industry-attacks-surge-mobile-malware-spreads-threatlabz-2025-mobile-iot-ot), 5 novembre 2025.
