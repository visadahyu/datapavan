---
title: "v2rayNG, NekoBox, FlClash y Clash Mi vienen configurados por defecto para usar servidores DNS de Alibaba o Tencent en algunas consultas"
date: 2026-12-19
categories: ["own-findings", "vpns", "data"]
params:
  head: "v2rayNG, NekoBox, FlClash, Clash Mi: Alibaba entre sus DNS"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md"
  source2: "v2rayNG en GitHub"
  link2: "https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158"
  what: "Datapavan leyó el 19 de diciembre el código fuente público de cuatro apps de Android que la gente usa con servidores proxy. Cada una resuelve algunos nombres en el propio teléfono, directamente desde la dirección de red del usuario, y sus ajustes por defecto indican para esas consultas AliDNS, gestionado por Alibaba, o DNSPod, gestionado por Tencent: v2rayNG, para los sitios que sus reglas envían fuera del túnel; NekoBox, para esos y para los nombres de los servidores proxy a los que se conecta; FlClash, siempre que un perfil no traiga ajustes de DNS propios; Clash Mi, en todas las listas de servidores DNS que fija, por delante de los de Google y Cloudflare. No se leyó cómo usa estas listas el núcleo de FlClash y Clash Mi ni qué nombres resuelve en el teléfono. El repositorio de NekoBox está archivado; las otras tres siguen manteniéndose."
  why: "Quien gestiona un servidor así conoce esos nombres y la dirección que preguntó, aunque no el tráfico en sí. Los ajustes de cada app te permiten cambiar su servidor DNS directo, y las listas de DNS de Clash Mi y FlClash, por uno en el que confíes."
  disputed: "No se preguntó a los creadores, como indica la norma publicada de Datapavan sobre el comportamiento propio de una app. Datapavan no buscó en los gestores de incidencias de las apps debates anteriores sobre estos valores por defecto."
---

## Contexto

Antes de que un teléfono se conecte a un sitio web, busca el nombre del sitio en un resolvedor DNS, que convierte el nombre en una dirección. Quien gestiona ese resolvedor conoce cada nombre y la dirección que lo pidió. Las apps que la gente usa con servidores proxy, a menudo para eludir la censura, resuelven algunos nombres ellas mismas, en el teléfono, en lugar de hacerlo a través del servidor proxy: los nombres de los sitios que envían fuera del túnel («direct») y algunas consultas propias. Esas consultas salen directamente, desde la dirección de red del propio usuario, hacia un resolvedor configurado en la app.

## Qué pasó

El 19 de diciembre de 2026, Datapavan leyó el código fuente público de cuatro de estas apps de Android, en el último commit de la rama principal de cada una, a través de la API de GitHub, y comprobó la última versión publicada cuando era distinta. Su laboratorio también había visto en uso uno de estos valores predeterminados. Encontró lo siguiente:

- **v2rayNG** (último código del 18 de diciembre, la versión preliminar 2.4.7): su resolvedor «doméstico», que aparece en sus ajustes como DNS directo, es por defecto 223.5.5.5, AliDNS, gestionado por Alibaba. Resuelve los nombres que sus reglas de enrutamiento envían directos, y esas consultas salen fuera del túnel. Con su conjunto de reglas predeterminado, esos nombres son nombres locales, los nombres de resolvedores públicos en China y sitios catalogados como chinos; un usuario que elija otras reglas, o añada reglas directas para otros sitios, envía esos nombres al mismo resolvedor salvo que lo cambie.
- **NekoBox** (versión 1.4.2, 9 de febrero de 2026): su resolvedor directo es por defecto AliDNS sobre HTTPS, y a través de él resuelve los nombres de los servidores proxy a los que se conecta el usuario, el nombre de su resolvedor remoto y los nombres que sus reglas envían directos. En una prueba de laboratorio en noviembre de 2026, se vio la propia conexión de NekoBox 1.4.2 dirigirse a 223.5.5.5 en el puerto 443. Su repositorio está archivado, en solo lectura, así que no cabe esperar ningún cambio de este valor predeterminado.
- **FlClash** (17 de diciembre, igual en la versión v0.9.6): cuando un perfil no trae ajustes de DNS propios, activa el DNS con dos resolvedores, DNSPod sobre HTTPS, gestionado por Tencent, y AliDNS sobre HTTPS. Si el usuario activa los ajustes de DNS propios de la app, los valores de partida vuelven a poner primero resolvedores chinos.
- **Clash Mi** (18 de diciembre, igual en la versión v1.0.34.2003): por defecto sustituye los ajustes de DNS de un perfil por los suyos, y cada una de sus cuatro listas de resolvedores empieza por AliDNS (223.5.5.5) y DNSPod (119.29.29.29), antes que los de Google y Cloudflare.

Según la regla del proyecto para el comportamiento propio de una app (ADR 0064, decisión 1), esto se publica directamente, y no se consultó antes a los creadores.

## A quién afecta

Los usuarios de estas cuatro apps en Android. Alibaba o Tencent pueden conocer algunos de los nombres que busca el teléfono del usuario, junto con la dirección de red del propio usuario: en v2rayNG y NekoBox, los nombres de los sitios enviados directos, y en NekoBox también los nombres de los servidores proxy a los que se conecta el usuario, sean cuales sean las reglas. En FlClash y Clash Mi, las listas para esos nombres están formadas por estos resolvedores o encabezadas por ellos. Se trata de nombres, no del contenido del tráfico del usuario, y el servidor proxy sigue transportando el tráfico que las reglas envían a través de él. En v2rayNG y NekoBox, los resolvedores para los nombres enviados a través del proxy son por defecto los de Cloudflare y Google.

## Qué se puede hacer

Cada app tiene ajustes para cambiar estos resolvedores. La página de hallazgos del proyecto sugiere poner, en los ajustes de DNS de cada app, el resolvedor directo (o «doméstico») y, en Clash Mi y FlClash, cada lista, en un resolvedor de tu confianza; en FlClash, un perfil que traiga sus propios ajustes de DNS también sustituye al predeterminado. NekoBox ya no se mantiene, pero sus ajustes siguen permitiendo cambiar el resolvedor directo.

## Qué se discute o no se sabe

No se consultó a los creadores, y el proyecto no buscó en los gestores de incidencias de las cuatro apps debates anteriores sobre estos valores predeterminados; si llega una respuesta de un creador, se citará en la página de hallazgos. Sin comprobar: qué envía cada app a estos resolvedores en un teléfono, más allá de la conexión de NekoBox vista en el laboratorio; cómo elige el núcleo de FlClash y Clash Mi entre los servidores de una lista y qué otros nombres resuelve en el teléfono; otras versiones; y las bifurcaciones de estas apps.

## Fuentes

- Datapavan, [v2rayNG, NekoBox, FlClash and Clash Mi: default resolvers run by Alibaba and Tencent](https://github.com/visadahyu/datapavan/blob/main/docs/findings/vpn-clients-default-dns.md), 19 de diciembre de 2026.
- v2rayNG en GitHub, [AppConfig.kt, línea 158, en el commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt#L158).
- NekoBox en GitHub, [DataStore.kt, línea 117, en el commit 5768494](https://github.com/MatsuriDayo/NekoBoxForAndroid/blob/5768494d8ae3c74a057bb6d46c0f8dc071b0d821/app/src/main/java/io/nekohasekai/sagernet/database/DataStore.kt#L117).
- FlClash en GitHub, [clash_config.dart, líneas 22 a 33, en el commit 75e06da](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/lib/models/clash_config.dart#L22-L33).
- Clash Mi en GitHub, [clash_setting_manager.dart, líneas 178 a 225, en el commit f97cecd](https://github.com/KaringX/clashmi/blob/f97cecd716e975245c5945cb61d29ed92b17c31d/lib/app/modules/clash_setting_manager.dart#L178-L225).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 de diciembre de 2026.
