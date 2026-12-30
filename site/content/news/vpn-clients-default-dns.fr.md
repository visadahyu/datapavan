---
title: "v2rayNG, NekoBox, FlClash et Clash Mi sont réglés par défaut pour utiliser des résolveurs d’Alibaba ou de Tencent pour certaines requêtes DNS"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  head: "v2rayNG, NekoBox, FlClash, Clash Mi : Alibaba parmi les DNS"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG sur GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan a lu le 19 décembre le code source public de quatre applis Android que l’on utilise avec des serveurs proxy. Chacune résout certains noms sur le téléphone lui-même, directement depuis l’adresse réseau de l’utilisateur, et ses réglages par défaut désignent pour ces requêtes AliDNS, exploité par Alibaba, ou DNSPod, exploité par Tencent : v2rayNG pour les sites que ses règles envoient hors du tunnel ; NekoBox pour ceux-ci et pour les noms des serveurs proxy auxquels il se connecte ; FlClash dès qu’un profil n’apporte pas ses propres réglages DNS ; Clash Mi dans toutes les listes de résolveurs qu’il fixe, avant ceux de Google et de Cloudflare. La façon dont le cœur de FlClash et de Clash Mi utilise ces listes, et les noms qu’il résout sur le téléphone, n’ont pas été lus. Le dépôt de NekoBox est archivé ; les trois autres sont maintenus."
  why: "Celui qui exploite un tel résolveur apprend ces noms et l’adresse qui les a demandés, mais pas le trafic lui-même. Les réglages de chaque appli permettent de remplacer son résolveur direct, et les listes DNS de Clash Mi et de FlClash, par un résolveur de confiance."
  disputed: "Les auteurs n’ont pas été interrogés, comme le prévoit la règle publiée de Datapavan pour le comportement propre d’une appli. Datapavan n’a pas cherché dans les outils de suivi des applis d’éventuelles discussions antérieures sur ces valeurs par défaut."
---

## Contexte

Avant de se connecter à un site web, un téléphone recherche le nom du site auprès d’un résolveur DNS, qui transforme le nom en adresse. Celui qui gère ce résolveur apprend chaque nom et l’adresse qui l’a demandé. Les applis que les gens utilisent avec des serveurs proxy, souvent pour contourner la censure, résolvent elles-mêmes certains noms, sur le téléphone, plutôt que par le serveur proxy : les noms des sites qu’elles envoient hors du tunnel (« direct »), et certaines de leurs propres requêtes. Ces requêtes partent directement, depuis l’adresse réseau de l’utilisateur lui-même, vers un résolveur défini dans l’appli.

## Ce qui s’est passé

Le 19 décembre 2026, Datapavan a lu le code source public de quatre de ces applis Android, au dernier commit de la branche principale de chacune, via l’API de GitHub, et a vérifié la dernière version publiée lorsqu’elle différait. Son laboratoire avait aussi vu l’un de ces réglages par défaut en action. Il a constaté ce qui suit :

- **v2rayNG** (dernier code du 18 décembre, la préversion 2.4.7) : son résolveur « domestique », présenté dans ses réglages comme le DNS direct, est par défaut 223.5.5.5, AliDNS, géré par Alibaba. Il résout les noms que ses règles de routage envoient en direct, et ces requêtes sortent hors du tunnel. Avec son jeu de règles par défaut, ces noms sont des noms locaux, les noms de résolveurs publics en Chine et des sites répertoriés comme chinois ; un utilisateur qui choisit d’autres règles, ou ajoute des règles directes pour d’autres sites, envoie ces noms au même résolveur s’il ne le change pas.
- **NekoBox** (version 1.4.2, 9 février 2026) : son résolveur direct est par défaut AliDNS en HTTPS, et il résout par lui les noms des serveurs proxy auxquels l’utilisateur se connecte, le nom de son résolveur distant et les noms que ses règles envoient en direct. Lors d’un essai en laboratoire en novembre 2026, la propre connexion de NekoBox 1.4.2 a été vue partir vers 223.5.5.5 sur le port 443. Son dépôt est archivé, en lecture seule, si bien qu’aucun changement de ce réglage par défaut n’est à attendre.
- **FlClash** (17 décembre, identique dans la version v0.9.6) : quand un profil n’apporte pas ses propres réglages DNS, il active le DNS avec deux résolveurs, DNSPod en HTTPS, géré par Tencent, et AliDNS en HTTPS. Si l’utilisateur active les réglages DNS propres à l’appli, les valeurs de départ placent de nouveau des résolveurs chinois en tête.
- **Clash Mi** (18 décembre, identique dans la version v1.0.34.2003) : par défaut, il remplace les réglages DNS d’un profil par les siens, et chacune de ses quatre listes de résolveurs commence par AliDNS (223.5.5.5) et DNSPod (119.29.29.29), avant ceux de Google et de Cloudflare.

En vertu de la règle du projet pour le comportement propre d’une appli (ADR 0064, décision 1), ceci est publié directement, et les éditeurs n’ont pas été consultés au préalable.

## Qui est concerné

Les utilisateurs de ces quatre applis sous Android. Alibaba ou Tencent peuvent apprendre certains des noms que recherche le téléphone de l’utilisateur, avec l’adresse réseau de l’utilisateur lui-même : dans v2rayNG et NekoBox, les noms des sites envoyés en direct, et dans NekoBox aussi les noms des serveurs proxy auxquels l’utilisateur se connecte, quelles que soient les règles. Dans FlClash et Clash Mi, les listes pour ces noms sont composées de ces résolveurs ou commencent par eux. Il s’agit de noms, pas du contenu du trafic de l’utilisateur, et le serveur proxy transporte toujours le trafic que les règles font passer par lui. Dans v2rayNG et NekoBox, les résolveurs pour les noms envoyés par le proxy sont par défaut ceux de Cloudflare et de Google.

## Ce que l’on peut faire

Chaque appli a des réglages pour changer ces résolveurs. La page des constats du projet suggère de définir, dans les réglages DNS de chaque appli, le résolveur direct (ou « domestique ») et, dans Clash Mi et FlClash, chaque liste, sur un résolveur de confiance ; dans FlClash, un profil qui apporte ses propres réglages DNS remplace aussi le réglage par défaut. NekoBox n’est plus maintenu, mais ses réglages permettent toujours de changer le résolveur direct.

## Ce qui est contesté ou inconnu

Les éditeurs n’ont pas été consultés, et le projet n’a pas cherché dans les outils de suivi des problèmes des quatre applis d’éventuelles discussions antérieures sur ces réglages par défaut ; une réponse d’un éditeur, s’il en vient une, sera citée sur la page des constats. Non vérifié : ce que chaque appli envoie à ces résolveurs sur un téléphone, au-delà de la connexion de NekoBox vue en laboratoire ; la façon dont le cœur de FlClash et de Clash Mi choisit parmi les serveurs d’une liste et quels autres noms il résout sur le téléphone ; les autres versions ; et les forks de ces applis.

## Sources

- Datapavan, [v2rayNG, NekoBox, FlClash and Clash Mi: default resolvers run by Alibaba and Tencent](https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md), 19 décembre 2026.
- v2rayNG sur GitHub, [AppConfig.kt, ligne 158, au commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158).
- NekoBox sur GitHub, [DataStore.kt, ligne 117, au commit 5768494](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/database/DataStore.kt#L117).
- FlClash sur GitHub, [clash_config.dart, lignes 22 à 33, au commit 75e06da](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L22-L33).
- Clash Mi sur GitHub, [clash_setting_manager.dart, lignes 178 à 225, au commit f97cecd](https://github.com/KaringX/clashmi/blob/f97cecd716e975245c5945cb61d29ed92b17c31d/lib/app/modules/clash_setting_manager.dart#L178-L225).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 décembre 2026.
