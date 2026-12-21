---
title: "v2rayNG, NekoBox, FlClash y Clash Mi vienen configurados por defecto para usar servidores DNS de Alibaba o Tencent en algunas consultas"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG en GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan leyó el 19 de diciembre el código fuente público de cuatro apps de Android que la gente usa con servidores proxy. Cada una resuelve algunos nombres en el propio teléfono, directamente desde la dirección de red del usuario, y sus ajustes por defecto indican para esas consultas AliDNS, gestionado por Alibaba, o DNSPod, gestionado por Tencent: v2rayNG, para los sitios que sus reglas envían fuera del túnel; NekoBox, para esos y para los nombres de los servidores proxy a los que se conecta; FlClash, siempre que un perfil no traiga ajustes de DNS propios; Clash Mi, en todas las listas de servidores DNS que fija, por delante de los de Google y Cloudflare. No se leyó cómo usa estas listas el núcleo de FlClash y Clash Mi ni qué nombres resuelve en el teléfono. El repositorio de NekoBox está archivado; las otras tres siguen manteniéndose."
  why: "Quien gestiona un servidor así conoce esos nombres y la dirección que preguntó, aunque no el tráfico en sí. Los ajustes de cada app te permiten cambiar su servidor DNS directo, y las listas de DNS de Clash Mi y FlClash, por uno en el que confíes."
  disputed: "No se preguntó a los creadores, como indica la norma publicada de Datapavan sobre el comportamiento propio de una app. Datapavan no buscó en los gestores de incidencias de las apps debates anteriores sobre estos valores por defecto."
---
