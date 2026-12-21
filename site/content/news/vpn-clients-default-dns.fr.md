---
title: "v2rayNG, NekoBox, FlClash et Clash Mi sont réglés par défaut pour utiliser des résolveurs d’Alibaba ou de Tencent pour certaines requêtes DNS"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG sur GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan a lu le 19 décembre le code source public de quatre applis Android que l’on utilise avec des serveurs proxy. Chacune résout certains noms sur le téléphone lui-même, directement depuis l’adresse réseau de l’utilisateur, et ses réglages par défaut désignent pour ces requêtes AliDNS, exploité par Alibaba, ou DNSPod, exploité par Tencent : v2rayNG pour les sites que ses règles envoient hors du tunnel ; NekoBox pour ceux-ci et pour les noms des serveurs proxy auxquels il se connecte ; FlClash dès qu’un profil n’apporte pas ses propres réglages DNS ; Clash Mi dans toutes les listes de résolveurs qu’il fixe, avant ceux de Google et de Cloudflare. La façon dont le cœur de FlClash et de Clash Mi utilise ces listes, et les noms qu’il résout sur le téléphone, n’ont pas été lus. Le dépôt de NekoBox est archivé ; les trois autres sont maintenus."
  why: "Celui qui exploite un tel résolveur apprend ces noms et l’adresse qui les a demandés, mais pas le trafic lui-même. Les réglages de chaque appli permettent de remplacer son résolveur direct, et les listes DNS de Clash Mi et de FlClash, par un résolveur de confiance."
  disputed: "Les auteurs n’ont pas été interrogés, comme le prévoit la règle publiée de Datapavan pour le comportement propre d’une appli. Datapavan n’a pas cherché dans les outils de suivi des applis d’éventuelles discussions antérieures sur ces valeurs par défaut."
---
