---
title: "Le FBI alerte sur BADBOX 2.0 : des millions d’appareils domestiques infectés, certains avant l’achat"
date: 2025-06-05
categories: ["malware"]
params:
  head: "BADBOX 2.0 : des millions d’appareils infectés, selon le FBI"
  source: "FBI Internet Crime Complaint Center"
  link: "https://www.ic3.gov/PSA/2025/PSA250605"
  source2: "Google"
  link2: "https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/"
  what: "Le FBI a dit que des millions d’appareils, comme des boîtiers TV et des projecteurs, ont rejoint le botnet BADBOX 2.0 par des logiciels installés avant la vente ou des applis exigées lors de la configuration. Google, qui dit que le botnet a infecté plus de 10 millions d’appareils Android non certifiés, a poursuivi les opérateurs en justice."
  why: "Ce type de logiciel peut être là avant même que vous déballiez un appareil, et les appareils infectés finissent dans des services de proxy que des criminels utilisent."
  disputed: "Les affirmations de Google sur les opérateurs sont des allégations formulées dans sa plainte."
---

## Contexte

BADBOX a été rendu public pour la première fois en 2023 : des appareils Android vendus avec un logiciel malveillant à porte dérobée déjà installé. Les chercheurs Satori de HUMAN Security et leurs partenaires l’ont perturbé, et une partie de son infrastructure a été démantelée par le gouvernement allemand en décembre 2024. Le 5 mars 2025, HUMAN a signalé un successeur, BADBOX 2.0, qu’il a qualifié de plus grand botnet d’appareils de télévision connectée infectés jamais découvert.

## Ce qui s’est passé

HUMAN a constaté que BADBOX 2.0 commence par une porte dérobée sur des appareils grand public à bas prix, qui permet aux opérateurs de charger à distance des modules de fraude. La porte dérobée arrive de trois façons : préinstallée sur l’appareil, récupérée auprès d’un serveur de commande au premier démarrage de l’appareil, ou téléchargée par les utilisateurs depuis des boutiques d’applis tierces. Les opérateurs utilisaient les appareils pour la fraude publicitaire, au moyen de publicités cachées et de fenêtres de navigateur cachées, pour la fraude au clic et comme proxys résidentiels, en vendant l’accès à l’adresse IP d’un appareil sans l’autorisation de son propriétaire. HUMAN a souligné que les opérateurs peuvent envoyer aux appareils le code de leur choix. Il a identifié plus d’un million d’appareils infectés.

Le 5 juin 2025, l’Internet Crime Complaint Center du FBI a publié un avis de service public. Il avertissait que des criminels accèdent aux réseaux domestiques par l’intermédiaire d’appareils compromis tels que des boîtiers de streaming TV, des projecteurs numériques, des systèmes d’infodivertissement ajoutés aux voitures et des cadres photo numériques, soit parce que l’appareil contenait un logiciel malveillant avant l’achat, soit parce qu’il a téléchargé des applis requises contenant des portes dérobées, généralement pendant la configuration. Le FBI a dit que le botnet se compose de millions d’appareils infectés, que la plupart ont été fabriqués en Chine et que les appareils infectés peuvent être intégrés à des services de proxy résidentiel utilisés pour des activités criminelles.

Le 17 juillet 2025, Google a annoncé avoir poursuivi les opérateurs du botnet devant un tribunal fédéral de New York. Google a dit que BADBOX 2.0 avait compromis plus de 10 millions d’appareils non certifiés fonctionnant avec l’Android Open Source Project, qui ne dispose pas des protections de sécurité de Google, et qu’il avait mis à jour Google Play Protect pour bloquer automatiquement les applis associées à BADBOX. The Hacker News rapporte que la plainte vise 25 personnes ou entités non nommées en Chine.

## Qui est concerné

HUMAN indique que les appareils infectés sont des tablettes, boîtiers TV, projecteurs et appareils similaires moins chers, sans marque connue et non certifiés, fonctionnant avec l’Android Open Source Project, et non des appareils Android TV OS ou des appareils Android certifiés Play Protect. Il a vu du trafic lié à BADBOX 2.0 provenant de 222 pays et territoires ; plus d’un tiers des appareils infectés observés se trouvaient au Brésil, suivi des États-Unis, du Mexique et de l’Argentine.

## Ce que l’on peut faire

Le FBI énumère des signes pouvant indiquer un appareil infecté : un appareil qui exige de désactiver Google Play Protect, un appareil de streaming TV générique présenté comme débridé ou capable d’afficher du contenu gratuit, un appareil d’une marque inconnue, un appareil Android non certifié Play Protect, des boutiques d’applis suspectes et un trafic internet inexpliqué. Il invite à vérifier les appareils du réseau domestique et à envisager de débrancher ceux qui sont suspects, à éviter les applis de boutiques non officielles qui promettent du streaming gratuit, et à tenir à jour logiciels et firmware.

## Ce qui est contesté ou inconnu

Le FBI note qu’un seul indice ne prouve pas à lui seul une activité malveillante. Les affirmations concernant les opérateurs sont des allégations de Google dans sa plainte, pas des conclusions d’un tribunal. Les chiffres varient selon la source et la date : plus d’un million d’appareils dans le rapport de HUMAN de mars 2025, plus de 10 millions dans l’annonce de la plainte de Google en juillet 2025.

## Sources

- FBI Internet Crime Complaint Center, [Home Internet Connected Devices Facilitate Criminal Activity (I-060525-PSA)](https://www.ic3.gov/PSA/2025/PSA250605), 5 juin 2025.
- Google, [We're taking legal action against the BadBox 2.0 botnet](https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/), 17 juillet 2025.
- HUMAN Security, [HUMAN Exposes BADBOX 2.0 Scheme Infecting 1 Million Off-Brand Android Open Source Project Devices](https://finance.yahoo.com/news/human-exposes-badbox-2-0-110000595.html), communiqué de presse, 5 mars 2025.
- CSO Online, [Badbox Android botnet disrupted through coordinated threat hunting](https://www.csoonline.com/article/3840157/badbox-android-botnet-disrupted-through-coordinated-threat-hunting.html), 6 mars 2025.
- The Hacker News, [BADBOX 2.0 Botnet Infects 1 Million Android Devices for Ad Fraud and Proxy Abuse](https://thehackernews.com/2025/03/badbox-20-botnet-infects-1-million.html), 18 mars 2025.
- heise online, [Badbox 2.0: One million infected devices in the botnet](https://www.heise.de/en/news/Badbox-2-0-One-million-infected-devices-in-the-botnet-10327412.html), 25 mars 2025.
- The Hacker News, [Google Sues 25 Chinese Entities Over BADBOX 2.0 Botnet Affecting 10M Android Devices](https://thehackernews.com/2025/07/google-sues-25-chinese-entities-over.html), 18 juillet 2025.
