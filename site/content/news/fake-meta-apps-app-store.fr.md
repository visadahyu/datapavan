---
title: "Fausses applis iPhone Meta Muse et Ads Manager : des comptes Facebook visés"
date: 2026-12-17
categories: ["malware", "data"]
params:
  head: "Fausses applis Meta Muse et Ads Manager sur l’App Store"
  source: "Hussein Saleh"
  link: "https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/"
  source2: "Fox News"
  link2: "https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts"
  what: "Des applis de l’App Store d’Apple qui se faisaient passer pour Muse, l’assistant de Meta, ou pour Ads Manager étaient conçues pour s’emparer de comptes Facebook, a rapporté le chercheur indépendant Hussein Saleh les 1er et 17 décembre. Il a constaté qu’elles passaient le contrôle d’Apple comme des outils inoffensifs, puis qu’un serveur y activait une connexion à Facebook. La page de connexion était la vraie page de Facebook, ouverte dans la fenêtre de navigateur de l’appli elle-même, où l’appli peut lire la session ouverte. Plusieurs ont acheté des publicités qui les plaçaient au-dessus des applis de Meta dans la recherche de la boutique. Apple a confirmé avoir retiré les 19 applis de novembre et a dit que neuf d’entre elles pouvaient changer de fonctionnement après leur approbation."
  why: "L’authentification à deux facteurs n’aide pas ici : la personne se connecte au vrai Facebook, et la session est prise ensuite. Pour la même raison, dit Saleh, changer seulement le mot de passe peut ne pas suffire ; il faut aussi déconnecter les autres sessions. Une appli qu’Apple retire de la boutique peut rester sur un téléphone. L’affaire montre aussi qu’une place dans la boutique officielle, même en tête de la recherche, ne prouve pas qu’une appli vient de l’entreprise dont elle porte le nom."
  disputed: "Saleh a examiné trois des 19 applis de novembre ; il compte les autres parce qu’elles correspondent au même schéma. Dans une appli Muse, la connexion avait été livrée mais était encore désactivée quand il l’a capturée, et il n’a pas pu ouvrir le champ chiffré qui, selon lui, contient la destination de la session. Que cette appli envoie la session ailleurs est une déduction qu’il tire des applis précédentes. Aucune réponse d’Apple au sujet des applis Muse n’a été trouvée, et on ne sait pas combien de comptes ont été pris."
---

## Contexte

Apple contrôle les applis avant leur arrivée sur l’App Store. Saleh dit avoir signalé cette méthode à Apple pour la première fois le 19 juillet 2025. Les applis d’alors s’ouvraient comme un bloc-notes, une carte ou un portefeuille, puis affichaient plus tard une connexion à Facebook. Il s’est connecté dans l’une d’elles avec un compte de test de Meta. En deux à quatre heures, le compte avait perdu son compte publicitaire et son portefeuille business, et des publications qu’il n’avait pas écrites y sont apparues. Selon son récit, Apple a retiré les applis mais a clos son signalement, jugé hors du périmètre de son équipe de sécurité des produits.

Meta a lancé Muse, son agent d’IA personnel, le 8 septembre 2026. Ces applis avaient ainsi un nouveau nom à copier.

## Ce qui s’est passé

**En novembre,** 19 applis qui ressemblaient à Meta Ads Manager ou à Meta Business Suite ont été approuvées entre le 18 et le 30, chacune sous un compte de développeur différent. Le 30 novembre et le 1er décembre, deux d’entre elles ont occupé tour à tour la place payante au-dessus des applis de Meta dans une recherche sur « ads manager ». Lors d’un test, une appli fonctionnait comme un outil professionnel en mode avion et s’est transformée en « Meta Ads Manager » quelques secondes après la connexion au réseau, sans mise à jour. Dans les trois applis qu’il a examinées, Saleh a trouvé les noms des cookies de session de Facebook, les petits fichiers qui gardent une personne connectée, et des fonctions pour lire des cookies et envoyer des données. Il a publié son rapport le 1er décembre, et le 2 décembre les 19 avaient disparu.

**En décembre,** de nouvelles applis ont copié le logo de Muse ou celui de Business Suite. La capture que Saleh a faite de l’une d’elles, Muse Agent - Advertisers, montre un serveur qui lui remet à chaque lancement un écran complet de connexion à Facebook, avec un interrupteur sur arrêt. Il en a filmé une autre, Agen AI – Profit Tracker, en train de devenir sans mise à jour « Meta Agen AI », avec une connexion à Facebook. Les pages du serveur lui-même, écrit-il, décrivent un service auquel d’autres peuvent s’inscrire et qu’ils peuvent utiliser avec leurs propres applis. Sa liste de suivi indique que les applis qu’il rattache à ce serveur étaient toutes retirées le 19 décembre.

## Qui est concerné

Les personnes qui ont installé l’une de ces applis sur un iPhone ou un iPad et s’y sont connectées à Facebook. Avec la session, dit Saleh, un attaquant accède à tout ce que le compte contrôle : les Pages, les comptes publicitaires et leurs budgets, ainsi que les comptes Instagram et WhatsApp associés.

Consultée le 25 décembre 2026, sa liste compte 39 fausses applis Meta depuis juillet 2025, dont 38 retirées. Quelques-unes n’utilisaient que le nom de Muse et faisaient payer ; il n’y a trouvé aucune connexion à Facebook.

## Ce que l’on peut faire

- Avant de se connecter, vérifier le nom du développeur dans la boutique. Les applis de Meta sont publiées par Meta Platforms, Inc.
- Ne pas se fier au premier résultat de recherche s’il est signalé comme publicité.
- Comparer les applis du téléphone avec les noms de la liste de Saleh ou de celle de Fox News. Sur un iPhone, elles se trouvent dans Réglages, « Général », « Stockage de l’iPhone ».
- Qui s’est connecté dans une telle appli devrait la supprimer, changer le mot de passe Facebook depuis un appareil de confiance et déconnecter toutes les autres sessions, dans l’Espace Comptes ou les paramètres du Compte Meta, sous « Mot de passe et sécurité », « Lieux de connexion ». Saleh prévient que la session volée peut y ressembler à sa propre connexion.
- Qui gère un compte professionnel devrait aussi chercher des administrateurs et des partenaires inconnus, et vérifier les moyens de paiement et les dépenses récentes.
- Garder l’authentification à deux facteurs activée, conseille Fox News : elle protège toujours contre beaucoup d’autres attaques.

## Ce qui est contesté ou inconnu

Apple a dit à Fox News que neuf des 19 applis avaient des fonctions qui les modifiaient après l’approbation ; elle ne l’a pas dit des 19. Elle a aussi dit que les développeurs avaient été exclus de son programme ou étaient en train de l’être. Un porte-parole de Meta a qualifié les personnes derrière ces applis de « highly adversarial » (à peu près « très offensives ») et a conseillé de ne télécharger Ads Manager que depuis la fiche officielle de Meta.

The Hacker News cite cinq applis Muse comme s’emparant de comptes Facebook. La liste de Saleh dit que l’une des cinq, Muse Ai Prompt Helper: Agent, faisait payer son utilisation et ne prenait pas les sessions.

On ne sait pas qui est derrière ces applis. Saleh insiste sur le fait que les noms des vendeurs dans la boutique peuvent être des identités achetées, inventées ou volées ; aucun n’est donc donné ici.

## Sources

- Hussein Saleh, [Fake Meta Muse AI Apps Are Stealing Facebook Accounts on the App Store](https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/), 17 décembre 2026.
- Fox News, [Apple removes 19 fake apps targeting Facebook accounts](https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts), 14 décembre 2026.
- Hussein Saleh, [19 Fake Meta Ads Manager Apps Passed App Store Review in 12 Days. Apple Sold Two of Them Its Top Ad Slot](https://husseinsaleh.com/2026/12/01/fake-meta-ads-manager-apps-pass-app-store-review-apple-ads/), 1er décembre 2026, mis à jour le 2 décembre 2026.
- Hussein Saleh, [The Fake Meta Apps Apple Keeps Approving](https://husseinsaleh.com/fake-meta-apps-tracker/), consulté le 25 décembre 2026.
- The Hacker News, [Five Fake Meta Muse Apps on Apple's App Store Hijack Facebook Accounts Despite 2FA](https://thehackernews.com/2026/12/five-fake-meta-muse-apps-on-apples-app.html), 19 décembre 2026.
