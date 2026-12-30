---
title: "Apps de VPN gratuitas para Android: 29 de 281 tenían fugas"
date: 2026-12-28
categories: ["vpns", "data"]
params:
  source: "Charla en el 40C3 (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps"
  source2: "Wang et al. (NDSS 2026)"
  link2: "https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf"
  what: "De 281 apps de VPN gratuitas y populares de Google Play, 29 dejaban escapar tráfico que debían proteger, según comprobaron investigadores de tres universidades. Cuatro de ellas usaban un túnel sin ningún cifrado. Cinco apps obtenían sus ajustes de VPN sin cifrar, lo que permite que alguien en la misma red desvíe la conexión a un servidor propio. El estudio se publicó en febrero de 2026 y se presentó de nuevo en el congreso 40C3 el 28 de diciembre. Las apps se eligieron de los resultados de búsqueda de Google Play de noviembre de 2024 y se probaron antes de que saliera el artículo, así que pueden haber cambiado desde entonces."
  why: "Una app de VPN maneja todo el tráfico de internet de un teléfono. Quien usa una traslada su confianza del proveedor de internet al fabricante de la app. Los más graves de estos fallos no se ven en la app, señala The Hacker News. Una insignia tampoco lo aclara: once de las apps estudiadas habían recibido la insignia de Google Play por una revisión de seguridad independiente, dice la descripción de la charla."
  disputed: "Google dijo a The Hacker News en julio que actúa cuando comprueba que una app ha incumplido sus normas. No dijo si revisaría las apps nombradas por ese medio. Para entonces, dos de las cinco apps con ajustes sin cifrar ya no los enviaban así, según mostró una nueva prueba de los investigadores. No se sabe cómo se comportan hoy las apps."
---

## Contexto

Una VPN envía el tráfico de un teléfono por un túnel cifrado hasta el servidor del proveedor, de modo que el proveedor de internet o el dueño de una red wifi no puede leerlo. El proveedor de la VPN ocupa entonces su lugar.

Investigadores de la Universidad de Míchigan, la Universidad de Nuevo México y el IIT Delhi crearon un sistema, MVPNalyzer, para comprobar lo bien que lo hacen las apps de VPN para Android. Probaron apps que funcionan sin cuenta ni pago, en teléfonos con Android 14.

## Qué pasó

**Fugas.** 24 apps dejaban salir del túnel consultas DNS, que muestran qué sitios web visita alguien. Seis dejaban salir tráfico del navegador, y cuatro tenían túneles sin cifrado. Algunas apps están en más de uno de estos grupos; en total son 29.

**Datos sin cifrar.** 61 apps enviaban algunos datos sin cifrar fuera del túnel. En cinco de ellas, esos datos incluían el archivo con los ajustes de la VPN. Alguien en la misma red podría sustituirlo y llevar el teléfono a un servidor propio. Los investigadores confirmaron en sus propios teléfonos que esto funciona.

**Fáciles de reconocer.** 143 apps se podían reconocer como VPN por medios sencillos, como los puertos que usan. Cerca de dos tercios de ellas afirman, de forma abierta o implícita, que eluden los bloqueos.

**Rastreo.** 76 apps enviaban el ID de publicidad del teléfono. 246 apps, más del 80 por ciento, contactaban con direcciones que figuran en listas de servicios de publicidad y rastreo.

**Las cinco apps.** The Hacker News las nombró en julio, con sus nombres de paquete, porque varias comparten nombre con otras apps. En la nueva prueba de los investigadores en ese momento:

- VPN Pro (com.nebulatech.voocvpnpro) y Hexa VPN (com.secure.vpn.proxy) ya no enviaban el archivo sin cifrar.
- BambooVPN: Turbo Fast VPN (free.vpn.unblock.proxy.bamboovpn), Free VPN (com.appoxide.freevpn) y 101 VPN (com.shwe.vpn101) todavía lo hacían.

BambooVPN y VPN Pro habían respondido a los investigadores y prometido pasar a HTTPS. Las otras tres no habían respondido. Todo esto describe la situación de julio de 2026, no la de hoy.

## A quién afecta

A quienes usan una de las apps en las que el estudio encontró un problema. Según el recuento del artículo, estas apps se han instalado más de 2200 millones de veces; las 24 con fugas de DNS suman 360 millones. El estudio abarca solo apps gratuitas para Android y no dice nada sobre apps para iPhone.

## Qué se puede hacer

- Buscar la app en la tabla de la última página del [artículo](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf). Nombra las apps por tipo de problema y añade el nombre de paquete cuando varias comparten nombre. Muestra lo que se encontró entonces, no cómo es hoy una app. Cuatro de las cinco apps de arriba no están allí con los nombres que da The Hacker News, así que la ausencia de un nombre no libra a una app de sospecha.
- Preferir un proveedor que haya publicado una auditoría de seguridad independiente y reciente, aconseja The Hacker News, y desconfiar de las apps gratuitas llenas de anuncios.
- Tomar una insignia de «Verified» o la promesa de no guardar registros como un punto de partida, no como una prueba.

## Qué se discute o no se sabe

Las cifras difieren en algunos puntos. The Hacker News habla de 169 apps fáciles de reconocer y de 2400 millones de instalaciones; el artículo da 143 y 2200 millones, y este texto sigue el artículo.

Google dijo a The Hacker News que la insignia significa que una app ha superado una evaluación de seguridad de un laboratorio de la App Defense Alliance. La descripción de la charla no dice qué once apps tenían la insignia ni qué problemas se encontraron en ellas.

El artículo dice que los investigadores informaron a los proveedores de los fallos que se pueden explotar, pero no del rastreo ni de lo fácil que es reconocer una app. No se sabe qué ha cambiado desde la nueva prueba de julio.

## Fuentes

- Aaron Ortwein, [Can You Trust Your VPN? An Audit of 281 Android VPN Apps](https://media.ccc.de/v/40c3-3688-can-you-trust-your-vpn-an-audit-of-281-android-vpn-apps), charla en el 40C3, 28 de diciembre de 2026.
- Wayne Wang, Aaron Ortwein, Enrique Sobrados y otros, [MVPNalyzer: An Investigative Framework for Auditing the Security & Privacy of Mobile VPNs](https://www.ndss-symposium.org/wp-content/uploads/2026-s1573-paper.pdf), NDSS Symposium, febrero de 2026.
- The Hacker News, [Study of 281 Free Android VPN Apps Finds Traffic Leaks, Unencrypted Data, and Tracking](https://thehackernews.com/2026/07/study-of-281-free-android-vpn-apps.html), 10 de julio de 2026, actualizado el 12 de julio de 2026.
