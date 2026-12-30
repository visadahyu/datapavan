---
title: "UltraMob, software espía que se hacía pasar por soporte telefónico, estuvo seis meses en la App Store de Apple"
date: 2026-11-30
categories: ["spyware", "malware"]
params:
  head: "UltraMob: software espía durante seis meses en la App Store"
  source: "Osservatorio Nessuno"
  link: "https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html"
  what: "MySupport, una app para iPhone que estuvo unos seis meses de 2026 en la App Store de Apple, era software espía comercial, según informó el 30 de noviembre el grupo italiano de derechos digitales Osservatorio Nessuno. El grupo llamó UltraMob al software espía y lo atribuye a la empresa italiana Robco SpA. Una vez activada con un código, la app para iPhone podía grabar sonido, seguir la ubicación del teléfono y copiar contactos y fotos. Una versión para Android, que podía hacer más, se ofrecía en copias de las páginas de soporte de operadoras de telefonía en Italia. Páginas que imitaban a un hospital y a una lotería también empujaban a instalar el software espía."
  why: "Ninguna de las dos versiones llegaba sola a un teléfono: una persona tenía que instalarla y concederle los accesos que pedía. Por eso la señal de alarma es la petición. Conviene desconfiar de una página de soporte o de una llamada que pida instalar una app de fuera de la tienda, desactivar Play Protect, activar el acceso de accesibilidad, ejecutar un atajo o introducir un código. La app para iPhone muestra además que estar en la tienda oficial no demuestra que una app sea segura."
  disputed: "La atribución a Robco es de los propios investigadores, a partir de servidores compartidos, nombres coincidentes y registros mercantiles. Security Affairs informa de que Robco y una empresa vinculada, Makrovision, no respondieron a los mensajes; en las fuentes no se encontró respuesta de ninguna de las dos. Apple dijo que retiró la app porque un código oculto recopilaba datos de los usuarios en contra de sus normas. Security Affairs informa también de que los investigadores no encontraron víctimas infectadas, y las fuentes no dicen quién utilizó el software espía."
---

## Contexto

Osservatorio Nessuno, una organización sin ánimo de lucro formada por voluntarios, califica UltraMob de software espía de bajo coste. Este tipo de software espía no entra por fallos que nadie conoce todavía. Se apoya en una historia que lleva a la gente a instalarlo y a aprobar sus accesos. En abril de 2026 el grupo describió otro ejemplo procedente de Italia, Morpheus, que se vinculó a otra empresa.

## Qué pasó

El grupo empezó su investigación en febrero de 2026. El primer contacto con Apple fue el 1 de octubre, a través de un socio, y según la cronología del grupo Apple retiró MySupport el 7 de octubre. El informe se publicó el 30 de noviembre de 2026.

**En el iPhone,** MySupport se presentaba como una herramienta para comprobar la cobertura de la red. Una prueba de audio pedía a la persona que repitiera números, y así la app obtenía el micrófono. Las funciones para eliminar contactos e imágenes duplicados le daban los contactos y la fototeca. El espionaje solo empezaba después de que la persona ejecutara un atajo (una automatización para la app Atajos de Apple) e introdujera un código de una versión «Pro». Los investigadores creen que el código solo llegaba a personas elegidas, quizá por una llamada o un SMS. La última versión, del 30 de septiembre, también podía leer chats de WhatsApp mediante un fallo que ya era público. Eso funcionaba en iOS 26.0 a 26.6.1 y en una beta de iOS 27.0; Apple ya ha corregido el fallo.

**En Android,** las páginas de soporte copiadas ofrecían una app llamada Smart Scan. Al menos en un caso, informa The Hacker News, las instrucciones decían que se desactivara Google Play Protect, que se permitieran apps de orígenes desconocidos y que se concediera el acceso de accesibilidad. Con ese acceso, la app se daba a sí misma más permisos detrás de una falsa pantalla de espera. A partir de ahí podía:

- grabar el sonido y la pantalla, y hacer fotos;
- leer los chats de WhatsApp, Telegram y Facebook Messenger cuando se abrían;
- recopilar el historial de navegación y las notificaciones de Gmail;
- ocultar su icono, usar el nombre «Impostazioni» («Ajustes» en italiano) y bloquear los intentos de eliminarla.

## A quién afecta

Las páginas imitaban a las operadoras Very Mobile, TIM, Vodafone, WindTre, Lyca Mobile y Kena Mobile, la página de historiales médicos del hospital Istituto Ortopedico Rizzoli y el juego Lotto. El informe describe estos nombres como imitados, no como implicados. Las páginas estaban solo en italiano, pero el software espía también admite teléfonos configurados en otros idiomas, entre ellos inglés, francés y árabe.

Sensor Tower, que estima descargas, sitúa MySupport por debajo de 5000. Eso no muestra cuántas personas activaron el software espía.

## Qué se puede hacer

El informe recomienda estas comprobaciones a quien pueda haber sido un objetivo:

- Hacer memoria: tras un mensaje, una llamada o un corte del servicio, ¿alguien pidió instalar software, abrir un enlace, ejecutar un atajo o introducir un código de activación?
- En WhatsApp, Signal y Telegram, mirar la lista de dispositivos vinculados o de sesiones activas. Cerrar las que no se reconozcan y cambiar el PIN o la contraseña de la app.
- En la cuenta de Google, cerrar la sesión en los dispositivos que no se reconozcan y activar la verificación en dos pasos.
- En Android, abrir Ajustes, después «Accesibilidad», y ver qué apps descargadas están activadas ahí.
- En un iPhone, buscar en la app Atajos los atajos que uno no haya creado. En Ajustes, «Privacidad y seguridad», ver qué apps pueden usar el micrófono, los contactos, las fotos y la ubicación.
- Mirar en el uso de la batería si hay apps desconocidas, o que parezcan parte del sistema, en los primeros puestos de la lista.

Si algo no cuadra, contactar con Osservatorio Nessuno o con una organización de apoyo de confianza y, si es posible, no borrar antes la app: ayuda al análisis.

## Qué se discute o no se sabe

Los investigadores creen que MKV Srls, el editor que figuraba en la tienda, era una empresa hoy disuelta que servía para no exponer los nombres de las empresas principales. Hay otra empresa activa con el mismo nombre; los investigadores no se refieren a ella. Solo pudieron examinar una muestra para Android, la que llevaba el aspecto de Very Mobile, y creen firmemente que las demás páginas usaban el mismo software espía. Las fuentes difieren en las fechas: The Hacker News, que cita a Sensor Tower, dice que MySupport se publicó el 31 de marzo de 2026, mientras que la versión más antigua de la lista de los investigadores es del 2 de abril; Security Affairs señala que 404 Media sitúa la retirada de la App Store a finales de septiembre, no el 7 de octubre.

## Fuentes

- Osservatorio Nessuno, [UltraMob: Android and iOS Spyware framework](https://osservatorionessuno.org/blog/2026/11/ultramob-android-and-ios-spyware-framework/), 30 de noviembre de 2026.
- The Hacker News, [Commercial iPhone Spyware UltraMob Went Undetected on Apple's App Store for Six Months](https://thehackernews.com/2026/12/commercial-iphone-spyware-ultramob-went.html), 5 de diciembre de 2026.
- Security Affairs, [UltraMob: Italian Spyware That Got Onto Apple's App Store](https://securityaffairs.com/204381/malware/ultramob-italian-spyware-that-got-onto-apples-app-store.html), 1 de diciembre de 2026.
