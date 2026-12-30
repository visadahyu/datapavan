---
title: "Laboratorio de Datapavan: la app bancaria Blu leyó el portapapeles al abrirse y contactó con dos servicios de marketing"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  head: "La app bancaria Blu leyó el portapapeles al abrirse"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "En el teléfono propio del proyecto, con Android 11, la versión 3.11.0.40 de Blu, la app del banco digital de Bank Saman, leyó el portapapeles al abrirse; Android 11 no muestra ningún aviso de ello. Mientras se usaba, se conectó a WebEngage, un servicio de analítica de marketing, y a AdTrace, un servicio de atribución de instalaciones, además de al servidor del propio banco. Su versión publicada también lleva servidores de desarrollo y de pruebas y un ajuste de informes de fallos que apunta a un servidor de desarrollo, y su código puede leer identificadores del dispositivo, la ubicación y los contactos, y comprueba si hay root, VPN, emuladores y servicios de accesibilidad. Estos últimos puntos se leyeron en su código, no se vieron en funcionamiento."
  why: "Puede leer cualquier cosa copiada antes de abrir la app, como una contraseña o un código de un solo uso, y Android 11 y las versiones anteriores no lo avisan. Vaciar el portapapeles antes de abrirla y mantener denegados la ubicación y los contactos limitan lo que puede obtener; restablecer el ID de publicidad limita lo que los servicios de publicidad y marketing pueden vincular entre apps."
  disputed: "No se preguntó al banco, como indica la norma publicada de Datapavan sobre el comportamiento propio de una app. La prueba abarca una versión en un teléfono el 12 de noviembre de 2026; la versión actual, la 3.12.0.43, no se probó."
---

## Contexto

Blu es la app de Blu Bank, un banco digital del Bank Saman. Datapavan estudia cómo se comportan las apps de Android en un teléfono, y sus reglas sobre hallazgos en apps de otros creadores (ADR 0064) establecen que el comportamiento propio de una app, como lo que recoge, adónde lo envía y lo que comprueba en el teléfono, se publica directamente, sea quien sea el creador. Este hallazgo es de ese tipo, así que no se consultó al banco antes de publicarlo.

## Qué pasó

El 12 de noviembre de 2026, el proyecto probó la versión 3.11.0.40 de Blu (paquete com.samanpr.blu), instalada desde un archivo, en su propio teléfono con Android 11. Miró dos veces: una al abrir la app y otra durante unos dos minutos mientras se usaba. Las conexiones de red se leyeron de las tablas de sockets del propio teléfono y, en la primera mirada, de la parte de red del proyecto; el uso del portapapeles por la app se leyó del registro que lleva Android del acceso de cada app a operaciones protegidas. El archivo de instalación de la app también se leyó en un ordenador, sin ejecutarlo nunca allí.

Lo que se vio:

- **El portapapeles.** En la segunda mirada, el registro de Android fechaba la última lectura del portapapeles por Blu en el momento en que se abrió; no volvió a leerlo durante los dos minutos de uso. Android 11 no muestra ningún aviso cuando una app lee el portapapeles. No se vio qué hace Blu con lo que lee.
- **Dos servicios de marketing.** Mientras se usaba, Blu se conectó al servidor del propio banco y a WebEngage, un servicio de analítica de marketing, y a AdTrace, un servicio de atribución de instalaciones. Según el propio registro de Blu, se abrió una nueva conexión a WebEngage en el mismo segundo en que Blu perdió el foco. En la primera mirada, en los dos minutos posteriores a abrirla, solo se conectó a WebEngage. El contenido de estas conexiones está cifrado y no se leyó.

Lo que se leyó en el código y no se vio en ejecución:

- la compilación de producción nombra dos hosts del dominio del propio banco cuyos nombres los identifican como servidor de desarrollo y servidor de pruebas;
- contiene un ajuste para Sentry, un servicio de informes de fallos, que apunta a un host con nombre de servidor de desarrollo; no se vio ninguna conexión a él;
- el código, el de Blu o el de las bibliotecas que lleva, puede leer identificadores del dispositivo, el identificador publicitario, el operador de la SIM, la ubicación, los contactos, el portapapeles y el nombre de la red Wi-Fi, y comprueba si hay root, una VPN, un emulador, herramientas para modificar apps y servicios de accesibilidad. Esto es lo que el código puede hacer, no una prueba de que lo haga.

En el teléfono de prueba no se concedieron la cámara, el micrófono, la ubicación, los contactos ni el almacenamiento, así que Android habría rechazado cualquier lectura de la ubicación o de los contactos durante la prueba.

## A quién afecta

El hallazgo se refiere a la versión 3.11.0.40 en un teléfono con Android 11. El 19 de diciembre de 2026, la tienda web de Google Play respondió «no encontrado» para el paquete de la app en las tiendas de los tres países consultados, y la ficha de la app en Cafe Bazaar, una tienda de Android, mostraba la versión 3.12.0.43, actualizada el 14 de diciembre de 2026. Esa versión no se probó.

## Qué se puede hacer

La página de hallazgos del proyecto sugiere: antes de abrir Blu, copia algo inofensivo para que no quede nada sensible en el portapapeles (algunos teclados también pueden borrarlo), y en Android 12 y posteriores, fíjate en el breve mensaje que muestra Android cuando una app lee lo que copió otra; mantén denegados la cámara, la ubicación y los contactos salvo que una función que uses los necesite; restablece o elimina el identificador publicitario del teléfono en los ajustes de Android; e instala la app desde el canal propio del banco y mantenla actualizada.

## Qué se discute o no se sabe

No se consultó al banco, como establece ADR 0064 para el comportamiento propio de una app; si responde, su respuesta se citará en la página de hallazgos. Sin comprobar: el tráfico de la app tras iniciar sesión y lo que llevaba cada conexión; versiones distintas de la 3.11.0.40; si el código que lee identificadores, ubicación o contactos llega a llamarse alguna vez; el certificado de firma de la app frente a uno que publique el banco. Los hallazgos se basan en un teléfono, una versión y un día.

## Fuentes

- Datapavan, [Blu (bank app) 3.11.0.40: the clipboard, development hosts and marketing services](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md), 19 de diciembre de 2026.
- Cafe Bazaar, [ficha de Blu](https://cafebazaar.ir/app/com.samanpr.blu), consultada el 21 de diciembre de 2026.
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 de diciembre de 2026.
