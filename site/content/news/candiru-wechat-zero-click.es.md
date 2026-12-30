---
title: "Citizen Lab halla un exploit sin clic para WeChat en Android que Candiru parece haber producido; corregido en la 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  head: "WeChat para Android: exploit sin clic, corregido en 8.0.80"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab informó el 17 de diciembre de que la empresa de software espía Candiru parece haber producido un exploit que ejecutaba código dentro de WeChat para Android con todos los privilegios de la app. Una URL de avatar manipulada y una solicitud de amistad activaban dos fallos en los servidores de WeChat y cuatro en la app, uno de ellos en una copia desactualizada de la biblioteca SQLCipher; a la víctima le bastaba con abrir WeChat o volver a él. Citizen Lab encontró la consola del exploit y sus registros en un servidor que parecía operado por Candiru. Los registros mostraban que el exploit se lanzó contra números de Israel, Finlandia, China y Yemen, pero Citizen Lab estima que probablemente ningún cliente de Candiru usó el servidor y que pudo servir para desarrollo, pruebas o demostraciones del producto."
  why: "Citizen Lab avisó a Tencent el 1 de octubre y verificó que la cadena estaba bloqueada en los servidores de WeChat a más tardar el 10 de octubre. También comprobó que la app instalada desde Google Play era vulnerable. Las correcciones de la app llegaron primero en una reedición de la 8.0.79 y luego en la 8.0.80 y versiones posteriores. Citizen Lab insta a instalar las últimas actualizaciones; The Hacker News recomienda comprobar que se tiene la 8.0.80 o posterior, porque la cifra 8.0.79 por sí sola no indica qué compilación tiene un teléfono. Ignorar o rechazar la solicitud de amistad no protegía."
  disputed: "Tencent dijo a WIRED, según The Hacker News, que el impacto fue limitado, que se ha aplicado una corrección completa y que los usuarios no necesitan hacer nada; no dio cifras. Ni los registros ni el informe de Citizen Lab muestran que algún teléfono se infectara, y no se sabe si algún cliente llegó a usar el exploit contra personas reales. Integrity Partners, que compró los activos de Candiru en 2025, no respondió a WIRED."
---

## Contexto

WeChat y su app hermana Weixin, para usuarios de China continental, son apps de mensajería que también gestionan llamadas, pagos, juegos y miniapps de terceros; Tencent, su desarrolladora, dice que superan los 1400 millones de usuarios mensuales. Candiru es una empresa de software espía. Un exploit sin clic es aquel que no necesita ningún toque ni respuesta de su objetivo.

## Qué pasó

El 17 de diciembre de 2026, Citizen Lab, de la Universidad de Toronto, publicó un informe titulado BADFRIEND. A finales de septiembre de 2026, mientras rastreaban servidores de Candiru para un informe anterior, sus investigadores encontraron un servidor en Israel que mostraba una página titulada «Panel – WeChat Server». El panel parecía permitir a cualquier visitante lanzar un exploit contra cualquier número de WeChat; Citizen Lab no lo probó, pero el panel exponía registros de los que se deducían en gran parte los errores utilizados. Citizen Lab ejecutó entonces la cadena completa por su cuenta contra WeChat 8.0.79 del sitio web de WeChat y 8.0.77 de Google Play, y consiguió ejecutar su propio código.

La cadena tenía seis pasos y usaba dos errores en los servidores de WeChat y cuatro en la app de Android:

1. El atacante puso como URL de su avatar público un texto con comillas, que el servidor aceptó.
2. El atacante envió al objetivo una solicitud de amistad. El servidor copió la URL sin procesar en el mensaje que envió, lo que permitió al atacante añadir un campo propio.
3. La app del objetivo puso ese campo en una consulta a la base de datos sin escaparlo, lo que permitió al atacante inyectar órdenes en la base de datos.
4. Un fallo en la copia desactualizada de la biblioteca SQLCipher que usa WeChat, corregido por SQLCipher en la versión 4.15.0 el 28 de abril de 2026 (CVE-2026-51936), permitió a esas órdenes escribir en la base de datos de la app y poner en cola archivos para descargar desde el servidor del atacante.
5. Cuando el objetivo abrió WeChat o volvió a él, se ejecutaron las descargas; un error de ruta y una comprobación de integridad defectuosa les permitieron sustituir partes de XWeb, el componente web integrado de WeChat.
6. La siguiente vez que se abrió WeChat, cargó la versión del atacante, cuyo código se ejecutó entonces con todos los privilegios de WeChat.

Según Citizen Lab, lo único que se necesitaba del objetivo era abrir WeChat o traerlo al primer plano. Sin embargo, el XWeb sustituido solo se cargaba por sí solo en una cuenta que alguna vez hubiera abierto una miniapp de WeChat, un indicador que guardan los servidores de WeChat; en una cuenta nueva no se cargaba. The Hacker News señala que ignorar o rechazar la solicitud de amistad no protegía.

Citizen Lab avisó a Tencent el 1 de octubre de 2026. Las correcciones de la app aparecieron primero en una compilación 8.0.79 republicada con fecha del 8 de octubre; el 10 de octubre Citizen Lab verificó que los problemas del lado del servidor se habían mitigado o corregido; y la primera versión normal con las correcciones, la 8.0.80, salió el 28 de octubre.

## A quién afecta

La cadena ataca WeChat para Android. Citizen Lab la confirmó contra la 8.0.79 del sitio web de WeChat y la 8.0.77 de Google Play. Los registros del panel mostraban el exploit lanzado contra números de teléfono de Israel, Finlandia, China y Yemen. El informe no dice hasta qué versiones anteriores llega la vulnerabilidad.

## Qué se puede hacer

Citizen Lab insta a todos los usuarios a instalar las últimas actualizaciones de WeChat. The Hacker News señala que el número de versión 8.0.79 no muestra si un teléfono tiene la original o la republicada corregida, y que tener la 8.0.80 o posterior es la comprobación más segura.

## Qué se discute o no se sabe

Citizen Lab considera que el servidor que encontró probablemente no lo usaba un cliente de Candiru y que pudo servir para desarrollo, pruebas o demostraciones; ni sus registros ni su informe muestran que se infectara ningún teléfono, y no se sabe si algún cliente usó alguna vez el exploit contra personas reales. Tencent dijo a WIRED, según informa The Hacker News, que «el impacto fue limitado», que hay una corrección completa y que los usuarios no tienen que hacer nada; no dio cifras. Integrity Partners, que compró los activos de Candiru en 2025, no respondió a WIRED. The Hacker News añade que el informe no dice si los cambios en el servidor por sí solos protegen por completo a los teléfonos que siguen con compilaciones anteriores.

## Fuentes

- Citizen Lab, [BADFRIEND: A Look at Candiru's In-the-Wild Zero-Click Exploit Against Android WeChat Users](https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/) (informe 197), 17 de diciembre de 2026.
- The Hacker News, [Candiru-Linked WeChat Exploit Enabled Zero-Click Code Execution on Android via Friend Requests](https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html), 17 de diciembre de 2026.
