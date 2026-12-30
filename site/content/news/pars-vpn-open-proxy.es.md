---
title: "Laboratorio de Datapavan: Pars VPN ejecutaba en el teléfono un proxy abierto, sin contraseña, mientras estaba conectada"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "Pars VPN abría en el teléfono un proxy sin contraseña"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Mientras Pars VPN 1.11.1, que figura en Google Play como Iran IP Connect, estaba conectada, ejecutaba en el teléfono un proxy que aceptaba SOCKS5 y HTTP sobre TCP, y SOCKS5 sobre UDP, sin contraseña. Datapavan lo encontró en su propio teléfono con Android 11 el 12 de noviembre de 2026 y lo comunicó a Google Play el 19 de diciembre. La versión 1.11.4, actualizada el 16 de diciembre, no se probó."
  why: "Otras apps del teléfono podrían enviar su tráfico por el servidor de Pars VPN sin preguntarte y saber, por el puerto abierto, que la VPN está activa. Una app con acceso a internet puede llegar a un puerto así, pero el laboratorio hizo la prueba desde el shell del propio teléfono, no desde una segunda app, y no comprobó si por él queda expuesto algo más. Mientras no se conozca una versión corregida, conéctate solo mientras usas la app que la necesita, desconéctate después e instala apps solo de fuentes en las que confíes."
  disputed: "No se avisó antes al fabricante: no se pudo identificar al propietario de la app, así que el aviso fue a Google Play. El fabricante no ha hecho comentarios públicos."
---

## Contexto

Pars VPN aparece en Google Play como «Iran IP Connect», del desarrollador «EverythingStudio». Su ficha dice que su finalidad principal es dar a los usuarios una dirección IP iraní para que puedan acceder desde el extranjero a sitios y servicios iraníes, como bancos y portales del gobierno, y que no es un servicio de VPN tradicional. El 19 de diciembre de 2026, la ficha mostraba más de 100 000 descargas, anuncios y compras dentro de la app. Muchas apps de VPN ejecutan un pequeño proxy dentro del teléfono; cuando ese proxy no pide contraseña, otras apps del mismo teléfono pueden usarlo. Ya se habían comunicado públicamente puertos de proxy locales sin contraseña en apps de VPN, por ejemplo en el gestor de incidencias de v2rayNG en abril de 2026.

## Qué pasó

El 12 de noviembre de 2026, Datapavan probó la versión 1.11.1 de la app, instalada desde Google Play, en el propio teléfono del proyecto con Android 11, con la app conectada en su modo VPN. Las pruebas se hicieron desde el shell del propio teléfono, a través de la dirección de bucle invertido interna del teléfono, no desde una segunda app.

El hallazgo: mientras Pars VPN está conectada, ejecuta en el teléfono un proxy, en 127.0.0.1 puerto 1080, que no pide contraseña.

- Aceptó conexiones SOCKS5 sin contraseña, incluso de un cliente que ofrecía una.
- El mismo puerto funcionó como proxy HTTP: una petición de una página de prueba pasó por el servidor de la VPN y la página volvió.
- También retransmitió UDP sin contraseña: una consulta DNS a un resolvedor público pasó por el servidor de la VPN y la respuesta volvió.
- Cuando otra app tomó el control de la VPN del teléfono, Android detuvo la VPN de Pars VPN y el puerto se cerró.

Nada en el menú de la app activa o desactiva este proxy; está ahí siempre que la VPN está conectada.

Según la regla del proyecto para las apps cuyo propietario no se puede identificar (ADR 0064, decisión 4), no se avisó primero al creador. El certificado de firma de la app no nombra a nadie, y los datos del desarrollador en la ficha de la tienda no se pudieron vincular con el firmante. El proyecto denunció la app a Google Play el 19 de diciembre de 2026 mediante su formulario de infracción de políticas, en la categoría Device and Network Abuse, sin detalles de reproducción, y publicó el hallazgo el mismo día. No se publican pasos de reproducción.

## A quién afecta

Los usuarios de Pars VPN versión 1.11.1 en Android, mientras la VPN está conectada. La ficha mostraba la versión 1.11.4, actualizada el 16 de diciembre de 2026, que no se probó.

## Qué se puede hacer

La página de hallazgos del proyecto sugiere: conecta Pars VPN solo mientras uses la app que la necesita y desconéctala después, ya que el puerto se cierra cuando la VPN está apagada; instala apps solo de fuentes en las que confíes, ya que otras apps del teléfono podrían usar el proxy mientras Pars VPN está activa; y, si la app desaparece de Google Play, no instales copias de sitios web o canales desconocidos, ya que una copia instalada sigue funcionando pero no recibe actualizaciones. Para ayuda personal, el Digital First Aid Kit enumera líneas de ayuda gratuitas, entre ellas la Digital Security Helpline de Access Now. No se conoce ninguna versión corregida.

## Qué se discute o no se sabe

El laboratorio llegó al puerto desde el shell del teléfono. Una app corriente con acceso a internet puede llegar al mismo puerto de bucle invertido, así funciona Android, pero no se hizo una prueba desde una segunda app. Sin comprobar: otras versiones, incluida la 1.11.4; si las apps excluidas de la VPN pueden llegar al puerto; si pueden hacerlo otros dispositivos de la misma red Wi-Fi; una conexión SOCKS5 completa por TCP (esa comprobación se detuvo en el saludo); y si una app puede averiguar la dirección del servidor de la VPN a través del puerto. Las pruebas mostraron que el puerto transporta tráfico a través del servidor de la VPN; no se probó si expone algo más. El creador no ha hecho comentarios públicos. El hallazgo se basa en un teléfono, una versión y un día.

## Fuentes

- Datapavan, [Pars VPN ("Iran IP Connect") 1.11.1: an open proxy on the phone while it is connected](https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md), 19 de diciembre de 2026.
- Google Play, [ficha de Iran IP Connect](https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn), consultada el 21 de diciembre de 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 de diciembre de 2026.
- v2rayNG, [incidencia #5467](https://github.com/2dust/v2rayNG/issues/5467), abril de 2026.
