---
title: "WhatsApp avertit environ 90 personnes du logiciel espion de Paragon ; traces trouvées sur des téléphones Android"
date: 2025-01-31
categories: ["spyware"]
params:
  head: "Spyware Paragon : WhatsApp avertit environ 90 personnes"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html"
  what: "WhatsApp a prévenu environ 90 comptes qu’il pensait visés par Graphite, de Paragon, dont des journalistes et des membres de la société civile, après avoir stoppé une attaque qui ne nécessitait aucun appui sur l’écran. Citizen Lab a ensuite signalé des signes d’infection sur des téléphones Android en Italie."
  why: "Citizen Lab note que les journaux d’Android sont sporadiques : ne trouver aucune trace ne prouve donc pas qu’un téléphone n’a jamais été infecté."
  disputed: "Le président de Paragon a dit que le résumé de Citizen Lab contenait plusieurs inexactitudes, sans les nommer. Le gouvernement italien a d’abord nié être au courant, puis a confirmé qu’il était client de Paragon et que son service de renseignement avait utilisé Graphite, et a nié avoir visé des journalistes."
---

## Contexte

Paragon Solutions a été fondée en Israël en 2019 et vend à des gouvernements un logiciel espion appelé Graphite. Elle se présente comme différente de fournisseurs comme NSO Group, avec des garde-fous contre les abus ; un haut dirigeant a dit en 2021 qu’elle ne vendrait qu’à des gouvernements respectant les droits fondamentaux, note Citizen Lab. En décembre 2024, elle a été rachetée par le groupe d’investissement américain AE Industrial Partners, rapporte The Hacker News.

## Ce qui s’est passé

Citizen Lab a cartographié une infrastructure de serveurs qu’il attribue à Graphite et a partagé les détails avec Meta, qui a dit qu’ils avaient été déterminants pour son enquête. WhatsApp a ensuite trouvé et stoppé un exploit de Paragon qui ne nécessitait aucune action de la cible. The Hacker News rapporte que WhatsApp a neutralisé l’attaque en décembre 2024 et qu’on la soupçonnait d’impliquer un fichier PDF piégé envoyé à des personnes ajoutées à des groupes WhatsApp. Le 31 janvier 2025, WhatsApp a prévenu environ 90 comptes qu’il pensait visés, dont des journalistes et des membres de la société civile, dans plus de deux douzaines de pays, et a adressé à Paragon une mise en demeure.

Le 19 mars 2025, Citizen Lab a publié « Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations ». Il a analysé les téléphones Android de trois personnes en Italie qui avaient reçu la notification de WhatsApp : un journaliste et deux personnes d’une organisation qui secourt des migrants en mer. À l’aide d’une trace forensique Android qu’il appelle BIGPRETZEL, et que WhatsApp a confirmé croire associée à Paragon, Citizen Lab a trouvé des signes d’infection sur deux des trois téléphones. Sur l’un d’eux, le logiciel espion a fonctionné à plusieurs dates entre le 22 décembre 2024 et le 31 janvier 2025, et avait aussi infecté deux autres applis, dont une messagerie populaire. Le rapport identifie aussi des déploiements présumés de Graphite en Australie, au Canada, à Chypre, au Danemark, en Israël et à Singapour, ainsi que des liens possibles avec la Police provinciale de l’Ontario, au Canada.

## Qui est concerné

Les utilisateurs de WhatsApp prévenus par WhatsApp, dans de nombreux pays ; le gouvernement italien a dit que sept citoyens italiens en faisaient partie et que les numéros de téléphone visés étaient liés à plusieurs pays européens. Les constats forensiques de Citizen Lab portent sur des téléphones Android en Italie. Il a aussi analysé l’iPhone d’une personne travaillant étroitement avec les cibles italiennes, qui avait reçu une notification de menace d’Apple, et a trouvé une tentative, en juin 2024, de l’infecter avec un logiciel espion inédit, qu’Apple a dit avoir corrigée dans iOS 18 ; il n’est pas établi que cette tentative venait de Paragon.

## Ce que l’on peut faire

WhatsApp a prévenu les utilisateurs concernés et leur a donné des informations sur la façon de se protéger, rapporte The Hacker News. Citizen Lab a proposé aux personnes de la société civile prévenues une analyse forensique facultative. Citizen Lab avertit que les journaux d’Android sont lacunaires : ne pas trouver de trace BIGPRETZEL sur un téléphone ne montre pas qu’il n’a pas été piraté, car les journaux pertinents peuvent ne pas avoir été enregistrés ou avoir été écrasés.

## Ce qui est contesté ou inconnu

Le président exécutif de Paragon a dit à Citizen Lab que le résumé de son rapport contenait « plusieurs inexactitudes », sans dire lesquelles, même quand on le lui a demandé. Le gouvernement italien a d’abord nié en avoir connaissance, le 6 février 2025. Le 12 février, un ministre a confirmé que le gouvernement était client de Paragon, et le directeur du service de renseignement extérieur AISE a dit à une commission parlementaire que son agence avait utilisé Graphite, tout en niant avoir espionné des journalistes et des militants. Le gouvernement a ensuite dit avoir suspendu l’utilisation, d’un commun accord avec Paragon, dans l’attente d’une enquête. On ne sait pas qui a mené les attaques contre les personnes prévenues, ni combien de temps la campagne a duré.

## Sources

- Citizen Lab, [Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations](https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/), 19 mars 2025.
- The Hacker News, [Meta Confirms Zero-Click WhatsApp Spyware Attack Targeting 90 Journalists, Activists](https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html), 1er février 2025, mis à jour.
