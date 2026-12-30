---
title: "La FTC interdit à X-Mode de vendre des données de position sensibles collectées par des applis"
date: 2024-01-09
categories: ["law", "data"]
params:
  head: "La FTC interdit à X-Mode la vente de localisations sensibles"
  source: "US Federal Trade Commission"
  link: "https://www.ftc.gov/news-events/news/press-releases/2024/01/ftc-order-prohibits-data-broker-x-mode-social-outlogic-selling-sensitive-location-data"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/ftc-bans-data-broker-from-selling-americans-location-data"
  what: "Une ordonnance proposée en janvier 2024 et finalisée en avril de la même année interdit à X-Mode (aujourd’hui Outlogic) de vendre des données de position sensibles collectées par son SDK dans d’autres applis, par ses propres applis et auprès d’autres courtiers. La FTC est parvenue à des ordonnances similaires avec Gravy Analytics et, dans un projet d’accord de 2026, avec Kochava."
  why: "La FTC a dit qu’un SDK présent dans des applis ordinaires alimentait ces données, et que X-Mode ne respectait pas de façon fiable les refus de certains utilisateurs d’Android."
  disputed: "Outlogic a dit qu’elle était en désaccord avec les implications du communiqué de la FTC et que celle-ci n’avait constaté aucun usage abusif des données."
---

## Contexte

Les courtiers en données achètent et vendent des données de localisation collectées sur les téléphones. La Federal Trade Commission (FTC) des États-Unis explique que les données de localisation brutes vendues par X-Mode étaient liées à des identifiants publicitaires mobiles, des identifiants uniques de chaque téléphone, et n’étaient pas anonymisées : elles pouvaient relier le téléphone d’une personne aux lieux qu’elle avait fréquentés. X-Mode les collectait par un kit de développement logiciel (SDK) intégré aux applis d’autres entreprises, par ses propres applis, et en les achetant à d’autres courtiers.

## Ce qui s’est passé

Le 9 janvier 2024, la FTC a annoncé un projet d’ordonnance contre X-Mode Social et Outlogic, l’entreprise basée en Virginie vers laquelle X-Mode a transféré l’essentiel de ses activités en 2021. C’était le premier accord de la FTC avec un courtier en données portant sur la collecte et la vente de données de localisation sensibles.

La plainte de la FTC reprochait à l’entreprise de ne pas avoir eu, jusqu’en mai 2023, de règles pour retirer des données qu’elle vendait les lieux sensibles, comme les cliniques médicales et de santé reproductive, les lieux de culte et les refuges pour victimes de violences conjugales, et de ne pas s’être prémunie contre l’usage qu’en faisaient les acheteurs. Elle vendait des données de localisation à des centaines de clients, de l’immobilier à la finance, ainsi qu’à des sous-traitants privés de l’État. La FTC a dit que l’entreprise ne s’était pas assurée que les utilisateurs de ses propres applis, Drunk Mode et Walk Against Humanity, ou des applis intégrant son SDK, étaient pleinement informés de l’utilisation de leurs données de localisation, et qu’elle fournissait à ces applis des modèles d’avis de confidentialité qui ne disaient pas qui recevrait les données. Selon la plainte, elle n’a pas non plus respecté les demandes de certains utilisateurs d’Android de refuser le pistage et les publicités personnalisées.

L’ordonnance interdit à l’entreprise de partager ou de vendre des données de localisation sensibles. Elle doit aussi supprimer les données de localisation collectées auparavant, sauf si les consommateurs ont donné leur consentement ou si les données ont été rendues non sensibles ; vérifier que ses fournisseurs de données obtiennent un consentement éclairé ; empêcher les acheteurs de relier ses données à des lieux qui accueillent des personnes LGBTQ+ ou à des manifestations, ou de s’en servir pour identifier une personne ; et mettre en œuvre un programme de protection de la vie privée. La FTC a rendu l’ordonnance définitive le 12 avril 2024.

La FTC a ensuite obtenu des ordonnances similaires avec d’autres courtiers. Le 14 janvier 2025, elle a rendu définitive une ordonnance avec Gravy Analytics et sa filiale Venntel, leur interdisant de vendre des données de localisation sensibles. Le 4 mai 2026, elle a annoncé un projet d’accord dans sa procédure de 2022 contre Kochava et sa filiale Collective Data Solutions, qui leur interdirait de vendre ou de partager des données de localisation sensibles sans le consentement exprès et positif de la personne ; la page de l’affaire sur le site de la FTC mentionne l’ordonnance convenue, datée du 26 juin 2026.

## Qui est concerné

Les personnes aux États-Unis dont la localisation a été collectée par les applis intégrant le SDK de X-Mode, par ses propres applis ou par les courtiers auprès desquels elle achetait. Les sources ne nomment pas les applis tierces.

## Ce que l’on peut faire

En vertu de l’ordonnance, X-Mode/Outlogic doit offrir aux personnes un moyen simple et facile à trouver de retirer leur consentement à la collecte et à l’utilisation de leurs données de localisation et de les faire supprimer, ainsi qu’un moyen clair de demander à qui leurs données ont été vendues ou communiquées, ou de les faire supprimer des bases de données de tous ceux qui les ont reçues. L’ordonnance interdit aussi à l’entreprise de collecter ou d’utiliser les données de localisation des personnes qui ont refusé la publicité ciblée ou le pistage.

## Ce qui est contesté ou inconnu

Le président d’Outlogic a dit à The Markup que l’entreprise contestait ce que laissait entendre le communiqué de presse de la FTC, qu’après une longue enquête la FTC n’avait trouvé aucun cas de mauvaise utilisation de données et n’avait formulé aucune accusation de ce type, et que X-Mode avait toujours interdit contractuellement à ses clients de relier ses données à des lieux sensibles comme des établissements de santé. Les griefs de la FTC sont des allégations, que l’entreprise a réglées par un accord.

## Sources

- US Federal Trade Commission, [FTC Order Prohibits Data Broker X-Mode Social and Outlogic from Selling Sensitive Location Data](https://www.ftc.gov/news-events/news/press-releases/2024/01/ftc-order-prohibits-data-broker-x-mode-social-outlogic-selling-sensitive-location-data), 9 janvier 2024.
- BleepingComputer, [FTC bans data broker from selling Americans' location data](https://www.bleepingcomputer.com/news/security/ftc-bans-data-broker-from-selling-americans-location-data), janvier 2024.
- US Federal Trade Commission, [FTC Finalizes Order with X-Mode and Successor Outlogic](https://www.ftc.gov/news-events/news/press-releases/2024/04/ftc-finalizes-order-x-mode-successor-outlogic-prohibiting-it-sharing-or-selling-sensitive-location), 12 avril 2024.
- US Federal Trade Commission, [FTC Finalizes Order Prohibiting Gravy Analytics, Venntel from Selling Sensitive Location Data](https://www.ftc.gov/news-events/news/press-releases/2025/01/ftc-finalizes-order-prohibiting-gravy-analytics-venntel-selling-sensitive-location-data), 14 janvier 2025.
- US Federal Trade Commission, [FTC to Ban Kochava and Subsidiary from Selling Sensitive Location Data](https://www.ftc.gov/news-events/news/press-releases/2026/05/ftc-ban-kochava-subsidiary-selling-sensitive-location-data-settle-charges-they-sold-location-data), 4 mai 2026, et [la page de l’affaire](https://www.ftc.gov/legal-library/browse/cases-proceedings/ftc-v-kochava-inc).
- The Markup, [Federal Trade Commission Sanctions Location Data Broker X-Mode](https://themarkup.org/privacy/2024/01/11/federal-trade-commission-sanctions-location-data-broker-x-mode), 11 janvier 2024.
