---
title: "WhatsApp corrige trois failles ; l’une, dans l’appli Android, a pu servir avec des messages d’arnaque"
date: 2026-11-20
categories: ["flaws"]
params:
  head: "WhatsApp corrige trois failles, l’une peut-être exploitée"
  source: "WhatsApp"
  link: "https://www.whatsapp.com/security/advisories/2026"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html"
  what: "L’avis de sécurité de novembre de WhatsApp recense trois failles. Dans WhatsApp et WhatsApp Business pour Android avant la version 2.26.17.4, une réponse à une publicité spécialement conçue, affichée dans une discussion, pouvait amener le téléphone à charger un média depuis le serveur d’un attaquant et donc à révéler son adresse IP. Une autre faille Android, corrigée dans la version 2.26.35.74, permettait à un message conçu depuis un client non officiel d’effacer des fichiers WhatsApp locaux une fois touché. La troisième concernait la façon dont les applis vérifient les serveurs de Meta AI."
  why: "WhatsApp décrit la première faille comme jouant lorsque le message s’affiche dans une discussion, sans dire qu’il fallait le toucher. L’agence américaine CISA l’a ajoutée à sa liste de failles exploitées le 9 décembre, et WhatsApp conseille de garder l’appli à jour."
  disputed: "WhatsApp reste prudent dans ses propres termes : la faille a peut-être été exploitée avec des messages indésirables. Un porte-parole a dit croire qu’un escroc s’en servait pour rendre des messages d’arnaque plus crédibles, sans préciser combien de personnes étaient visées ni avec quel succès. WhatsApp dit n’avoir vu aucun signe d’exploitation des deux autres failles."
---

## Contexte

WhatsApp publie des avis de sécurité qui listent les failles corrigées par numéro CVE, avec les versions de l’appli concernées. Les publicités « Click to WhatsApp » permettent aux entreprises de lancer une discussion avec une personne à partir d’une publicité ; les réponses à ces publicités apparaissent dans un fil de discussion. Une adresse IP peut révéler la localisation approximative et le réseau d’une personne.

## Ce qui s’est passé

La page des avis de sécurité de WhatsApp pour 2026 liste trois failles sous une rubrique « November Update » ; la page ne donne pas de jour, et The Hacker News les a rapportées le 20 novembre 2026.

- **CVE-2026-23871.** Dans WhatsApp pour Android et WhatsApp Business pour Android avant la version 2.26.17.4, les liens de réponse aux publicités n’étaient pas entièrement vérifiés. Si un attaquant envoyait un média depuis un serveur qu’il contrôlait au moment où un message piégé de réponse à une publicité Click to WhatsApp était traité et affiché dans une discussion, le téléphone de la cible pouvait révéler son adresse IP à l’attaquant. L’équipe de sécurité de WhatsApp l’a elle-même découverte. The Hacker News lui attribue un score CVSS de 3,5.
- **CVE-2026-102769.** Dans WhatsApp pour Android avant la version 2.26.35.74, toucher un message « détails de la commande » piégé envoyé depuis un client non officiel pouvait déclencher une injection SQL qui supprimait des fichiers WhatsApp stockés sur le téléphone. Si l’utilisateur était en ligne à l’arrivée du message, elle pouvait aussi faire fuiter un bit d’information sur la base de données des discussions par un canal auxiliaire temporel. Un chercheur externe l’a signalée par le programme de bug bounty de Meta.
- **CVE-2026-44908.** Les applis ne vérifiaient pas correctement la chaîne de certificats dans le vérificateur des serveurs de calcul confidentiel de Meta AI, si bien qu’une personne à l’intérieur de l’infrastructure de Meta aurait pu contourner la racine de confiance matérielle. Elle touchait WhatsApp pour iOS avant 2.26.24.72, WhatsApp Business pour iOS et WhatsApp pour Mac avant 2.26.23.72, WhatsApp pour Android avant 2.26.23.74 et WhatsApp Business pour Android avant 2.26.23.70. Des chercheurs internes de Meta l’ont découverte.

Le 9 décembre 2026, l’Agence américaine de cybersécurité et de sécurité des infrastructures (CISA) a ajouté CVE-2026-23871 à son catalogue des vulnérabilités exploitées connues, laissant aux agences civiles fédérales américaines jusqu’au 23 décembre pour appliquer le correctif.

## Qui est concerné

Les utilisateurs de WhatsApp et de WhatsApp Business sous Android dont la version est antérieure aux versions corrigées citées plus haut, pour les deux premières failles ; et les utilisateurs de WhatsApp sous iOS, Mac et Android dont la version est antérieure aux versions indiquées, pour la troisième.

## Ce que l’on peut faire

WhatsApp conseille aux utilisateurs de tenir leurs applis et leurs appareils à jour. Sous Android, la faille des réponses aux publicités est corrigée à partir de la version 2.26.17.4 et celle des « détails de la commande » à partir de la 2.26.35.74. La description par WhatsApp de la faille des réponses aux publicités dit qu’elle agissait quand le message était traité et affiché dans une discussion, et ne mentionne aucun toucher.

## Ce qui est contesté ou inconnu

La formulation de WhatsApp sur la faille des réponses aux publicités est prudente : elle « pourrait avoir été exploitée en association avec certains messages de spam ». Un porte-parole a dit à The Hacker News que la faille avait été découverte en perturbant une campagne d’arnaque et que « nous pensons qu’un escroc l’utilisait pour rendre son message d’arnaque plus crédible ». WhatsApp n’a pas dit quelle était l’ampleur de l’activité ni si elle avait réussi. Pour la faille des « détails de la commande », WhatsApp dit n’avoir vu aucune preuve d’exploitation dans la nature. Pour la faille de Meta AI, il dit que tout certificat falsifié aurait d’abord dû être publié dans un registre de transparence tiers, et que ce registre confirme l’absence d’exploitation.

## Sources

- WhatsApp, [WhatsApp Security Advisories 2026](https://www.whatsapp.com/security/advisories/2026), November Update.
- The Hacker News, [WhatsApp Patches 3 Security Flaws, Including Android Bug Suspected of Use in Scams](https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html), 20 novembre 2026, mis à jour après le 9 décembre 2026.
