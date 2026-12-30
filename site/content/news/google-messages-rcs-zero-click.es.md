---
title: "Google Messages podía ejecutar código de un atacante por RCS, sin ningún toque; Google ha cerrado la vía de entrada"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "Google Messages: fallo RCS permitía ejecutar código sin clic"
  source: "Tower of Hanoi"
  link: "https://towerofhanoi.it/writeups/google-messages-rcs-rce/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html"
  what: "El 21 de diciembre, el investigador de seguridad Gabriele Digregorio publicó un ataque en el que mensajes enviados por RCS, el sucesor del SMS, ejecutaban código dentro de Google Messages en un teléfono Android sin que su dueño tocara ni abriera nada. La app guardaba cada archivo entrante con el nombre que le daba el remitente, sin comprobar que ese nombre se quedara en la carpeta de adjuntos. Así, el remitente podía dejar archivos en otros lugares del almacenamiento privado de la app, que después cargaba el propio control de spam de la app. Digregorio creó y probó el ataque en un Pixel 9 Pro XL y lo comunicó a Google el 2 de septiembre de 2026."
  why: "Google Messages descarga por defecto los adjuntos de RCS en segundo plano, de modo que un archivo puede llegar antes de que se abra el chat. Según la lectura que el investigador hace de compilaciones posteriores, Google ha cerrado la vía de entrada y ha hecho que la app rechace los dos tipos de archivo de los que dependía el ataque. La corrección llega con la app, no con una actualización de seguridad de Android, por lo que The Hacker News dice que la única forma de recibirla es mantener Google Messages al día desde Play Store."
  disputed: "Ninguna de las dos fuentes informa de un ataque real que usara este método. El investigador dice que la última etapa no funciona todas las veces y que dos de los fallos de fondo siguen en la app, aunque The Hacker News señala que su ataque solo llegaba a ellos por la entrada que ya está cerrada. Qué versión trajo cada corrección es una reconstrucción suya; dice que Google no respondió a esa pregunta ni a la de qué números CVE cubrirían los fallos."
---

## Contexto

RCS es un estándar de mensajería pensado para sustituir a SMS y MMS, con chats de grupo, confirmaciones de lectura y envío de archivos. Google Messages lo activa por sí solo donde el teléfono y la red lo admiten. La app también comprueba en el propio teléfono si los mensajes y los números son spam, con pequeños programas y modelos que descarga aparte de la app.

Un ataque sin clic es aquel que no necesita ningún toque ni respuesta de su objetivo.

## Qué pasó

El 21 de diciembre de 2026, Gabriele Digregorio publicó los detalles en el sitio web de Tower of Hanoi. El ataque une varias debilidades:

1. El atacante envía por RCS archivos cuyo nombre contiene caracteres de ruta. Google Messages usaba el nombre tal como llegaba y escribía los archivos fuera de la carpeta de adjuntos, en otras partes de su almacenamiento privado.
2. Dos de los archivos se hacen pasar por copias de seguridad de unos ajustes que indican a la app qué componentes del control de spam debe cargar. La siguiente vez que Android reinicia la app, los ajustes falsificados sustituyen a los auténticos.
3. Un mensaje de texto corriente de un número que no está entre los contactos pone en marcha el control de spam, que carga los archivos colocados.
4. Primero se ejecuta un pequeño script, en un intérprete integrado en la app. Un fallo de memoria en el código que procesa los modelos permite después que el programa del atacante se ejecute dentro de Google Messages.

La última etapa depende de cómo esté dispuesta la memoria en ese momento, así que puede fallar. Sin embargo, los archivos colocados sobreviven a un cierre inesperado, y basta otro mensaje corriente para volver a intentarlo. Según el artículo del investigador, para eliminarlos hay que borrar los datos de la app.

Los nombres manipulados no se pueden enviar desde la propia app Google Messages, que les quita los caracteres de ruta. El investigador envió los archivos directamente por los servicios RCS de Google, con una cuenta RCS en funcionamiento.

Comunicó el ataque el 2 de septiembre de 2026. Google aceptó el informe el 23 de septiembre y concedió el 19 de noviembre una bonificación de 5000 dólares por su novedad. Dice que Google también le comunicó que había retirado el intérprete de scripts a raíz del informe.

## A quién afecta

El ataque completo se creó y se probó para una sola combinación: un Pixel 9 Pro XL con Android 17, el parche de seguridad del 5 de agosto de 2026 y una compilación de Google Messages de finales de agosto de 2026. Al leer el código, el investigador encontró el primer fallo también en una compilación de Google Messages para relojes con Wear OS, pero no probó allí el resto. El ataque termina dentro del proceso de Google Messages; el artículo no muestra ningún paso más allá.

## Qué se puede hacer

Mantener Google Messages actualizado desde Play Store. The Hacker News dice que los teléfonos con las actualizaciones automáticas activadas ya tendrán las correcciones, y que una actualización de seguridad de Android no las trae.

Según el investigador, la comprobación de los nombres de archivo salió primero detrás de un interruptor que Google controla desde sus servidores y más tarde pasó a ser permanente. De las compilaciones corregidas solo da códigos de versión internos: 328483063 para la comprobación permanente y 329290063 para la compilación que rechaza los dos tipos de archivo.

## Qué se discute o no se sabe

Ninguna de las dos fuentes informa de un ataque contra personas reales. El investigador comparó 47 compilaciones públicas con ayuda de un modelo de IA y presenta la cronología resultante como el mejor intento posible; dice que Google no respondió cuando preguntó qué versiones contenían las correcciones. También dice que un segundo fallo de rutas de archivo y el fallo de memoria siguen en la app. The Hacker News añade que el ataque solo llegaba a ambos a través del primer fallo, que está corregido.

No se ha asignado ningún número CVE, según The Hacker News. El investigador mantiene por ahora en privado su código de ataque y tiene intención de publicarlo en las próximas semanas. Ninguna de las dos fuentes recoge una declaración de Google.

## Fuentes

- Tower of Hanoi, [From RCS Path Traversal to Zero-Click RCE in Google Messages](https://towerofhanoi.it/writeups/google-messages-rcs-rce/), de Gabriele Digregorio, 21 de diciembre de 2026.
- The Hacker News, [Researcher Chains RCS Attachment Flaw to Zero-Click Code Execution in Google Messages](https://thehackernews.com/2026/12/researcher-chains-rcs-attachment-flaw.html), 21 de diciembre de 2026.
