---
title: "ThreatFabric describe Bazuka, un malware para Android que se oculta tras una imagen de la pantalla de inicio"
date: 2026-11-18
categories: ["malware"]
params:
  head: "Bazuka: malware de Android tras una falsa pantalla de inicio"
  source: "ThreatFabric"
  link: "https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html"
  what: "ThreatFabric encontró Bazuka a finales de octubre mientras investigaba una app de retransmisión de tarjetas: un dropper, un núcleo y 23 módulos que registran lo que se teclea, capturan el PIN o el patrón de bloqueo de pantalla, leen los SMS y los códigos de un solo uso, cambian direcciones de monederos de criptomonedas en el portapapeles y retransmiten datos de tarjetas sin contacto. Mediante el servicio de accesibilidad desactiva el componente de protección de Google Play y activa «Depuración inalámbrica» para darse más acceso. Puede ocultar lo que hace tras una captura de la pantalla de inicio o de bloqueo."
  why: "La víctima instala primero una app desde una página de descarga, atraída por ejemplo con contenido para adultos; una vez que recibe el servicio de accesibilidad, el malware se concede sus propios permisos."
  disputed: "ThreatFabric no nombra bancos ni países atacados ni da un número de víctimas. Unos ajustes de su generador de droppers buscan ayudar a la app a superar la revisión de Google Play, lo que ThreatFabric interpreta como intención de sus autores de usar Google Play, pero no vio indicios de que eso haya ocurrido."
---

## Contexto

ThreatFabric, una empresa neerlandesa de seguridad móvil, estudia los troyanos bancarios: malware que roba dinero o el acceso a cuentas desde los teléfonos. Un tipo en auge, el malware de retransmisión NFC, lee la tarjeta bancaria sin contacto de la víctima a través del teléfono y retransmite sus datos a delincuentes situados en otro lugar. ThreatFabric explica que este malware suele tener un diseño sencillo: una app lectora, una app que emula la tarjeta y un servidor entre ambas.

## Qué pasó

El 18 de noviembre de 2026, ThreatFabric publicó su análisis de Bazuka, que encontró a finales de octubre de 2026 mientras investigaba un incidente con una app de retransmisión NFC. Lo que esperaba que fuera un simple envoltorio de un proyecto de código abierto resultó ser un framework de malware completo: un dropper o descargador, un núcleo y 23 módulos.

En la muestra que ThreatFabric pudo rastrear, el nombre de archivo del dropper apuntaba a contenido para adultos como cebo, un tema que dice que ahora es común. El dropper pide a la víctima permiso para instalar apps de otras fuentes y luego instala la siguiente fase, que carga el núcleo y los módulos que necesitan los operadores. Los delincuentes que atraen a las víctimas, llamados traffers, montan páginas de destino con un pretexto como apps de IPTV.

El núcleo envía datos del dispositivo al servidor de los operadores y espera órdenes. Se concede permisos a sí mismo mediante el servicio de accesibilidad y mediante ADB, el canal de depuración de Android: puede abrir los ajustes, activar «Opciones para desarrolladores» y «Depuración inalámbrica», y capturar el código de vinculación para conectarse él mismo al servicio de depuración. Usa el servicio de accesibilidad para desactivar el componente de protección de Google Play. Puede, cuando se le ordena, mostrar una captura de la pantalla de inicio o de la pantalla de bloqueo por encima de todo lo demás, una técnica de superposición que ThreatFabric dice no haber visto antes, y puede resistirse a ser desinstalado y borrar sus propios datos.

Entre los módulos hay un keylogger que busca números de tarjeta, direcciones de monederos y contraseñas; la captura del PIN, la contraseña o el patrón de la pantalla de bloqueo; leer, enviar y borrar SMS y quedarse con códigos de un solo uso; sustituir en el portapapeles direcciones de monederos BTC, ETH, TRC20 y SOL; leer los contactos; la ubicación; fotos, vídeo de la cámara y audio del micrófono; control remoto y transmisión de la pantalla; desvío de llamadas y solicitudes USSD; un proxy que dirige el tráfico de otros a través del teléfono; y la lectura de tarjetas bancarias sin contacto. El panel de control de los operadores, cuyo código estaba expuesto sin inicio de sesión, incluye modelos de lenguaje de IA que ayudan a los operadores a puntuar a las víctimas y gestionar las infecciones.

## A quién afecta

El informe se refiere a teléfonos Android. ThreatFabric no dice a qué bancos ni países ni a cuántas personas se dirigió. Señala que el núcleo busca elementos de pantalla en ruso, inglés, chino y japonés, y que ya está viendo los primeros intentos de usar el framework en ataques reales.

## Qué se puede hacer

Ninguna de las dos fuentes da consejos para los usuarios. El informe muestra que la infección que rastreó empezó con una app descargada de un sitio web, fuera de Google Play, que pedía permiso para instalar otras apps; que el malware buscó después el servicio de accesibilidad; y que activa por sí mismo «Opciones para desarrolladores» y «Depuración inalámbrica».

## Qué se discute o no se sabe

ThreatFabric no pudo obtener la fase que instala el dropper. Encontró en el panel de control ajustes para crear un dropper con permisos mínimos, para que la app pudiera superar más fácilmente la revisión de Google Play; lo interpreta como intención de los autores de distribuirlo a través de Google Play, pero dice que no ha visto indicios de que eso ocurriera. No nombra víctimas, bancos ni países, ni da una cifra de infecciones.

## Fuentes

- ThreatFabric, [Bazuka: The Fraud Framework That Can Do It All](https://www.threatfabric.com/blogs/bazuka-the-fraud-framework-that-can-do-it-all), 18 de noviembre de 2026.
- The Hacker News, [Bazuka Android Malware Uses Fake Screen Overlays to Hide Credential Theft and Device Control](https://thehackernews.com/2026/11/bazuka-android-malware-uses-fake-screen.html), 20 de noviembre de 2026.
