---
title: "ESET descubre TZRat, un malware para Android que se hace pasar por Chrome y transmite la pantalla sin el consentimiento habitual"
date: 2026-12-01
categories: ["malware"]
params:
  head: "TZRat: malware de Android que se hace pasar por Chrome"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET encontró TZRat, un malware que se hace pasar por el navegador Chrome, en teléfonos de Rumanía y los Emiratos Árabes Unidos en septiembre y octubre de 2026. Mediante el servicio de accesibilidad activa «Opciones para desarrolladores» y «Depuración inalámbrica», lee en pantalla el código de vinculación y vincula el teléfono consigo mismo. Después puede ejecutar comandos como el shell del sistema y transmitir la pantalla con la herramienta scrcpy, sin aviso de captura de pantalla ni icono, y registra lo que se teclea y el PIN o el patrón de bloqueo."
  why: "Una vez hecha la vinculación, no aparece ninguna otra solicitud de permiso. Si la vinculación tiene éxito, un dispositivo llamado tz-admin@android aparece en los ajustes de «Depuración inalámbrica» del teléfono."
  disputed: "Se desconoce cómo llega TZRat a los teléfonos. ESET no encontró rastro de él en Google Play y lo atribuye con confianza media a un grupo de habla china; el nombre Tianze Technology de su código pertenece a una empresa real cuyo nombre quizá se haya tomado prestado. Paneles de control de TZRat y del kit de exploits para iOS DarkSword estuvieron alojados en la misma dirección IP, pero ESET dice que no encontró pruebas sólidas de una relación entre ambos."
---

## Contexto

Android Debug Bridge (ADB) es una herramienta para desarrolladores que permite controlar un teléfono desde un ordenador: instalar apps, ejecutar comandos de shell y más. Desde Android 11 puede funcionar por Wi-Fi, pero solo tras una vinculación única pensada para requerir a una persona: pasar por varios menús, aprobar un aviso y escribir en el ordenador un código de seis dígitos que aparece en el teléfono. Por otro lado, Android normalmente solo deja que una app grabe la pantalla después de que el usuario lo acepte en un cuadro de diálogo, y luego muestra un icono de grabación.

## Qué pasó

El 1 de diciembre de 2026, ESET publicó su análisis de TZRat, un troyano de acceso remoto creado para robar información financiera. ESET lo recibió por primera vez el 22 de septiembre de 2026 y vio otra variante en dispositivos de Rumanía (26 de septiembre y 3 de octubre) y de los Emiratos Árabes Unidos (27 de septiembre). Se hacía pasar por el navegador Chrome.

Al abrirse, TZRat pide al usuario que active para él el servicio de accesibilidad. Una vez concedido, cubre la pantalla con una imagen falsa de carga de Chrome y, por debajo, recorre los ajustes por sí mismo: toca siete veces «Número de compilación» para desbloquear las «Opciones para desarrolladores», activa la «Depuración inalámbrica» y acepta la confirmación, abre la pantalla de vinculación, lee el código de seis dígitos y vincula el teléfono consigo mismo, con una biblioteca de vinculación que lleva incorporada. Para ello lleva un repertorio de frases en 38 idiomas y cubre 12 versiones de la interfaz de Android.

Una vez vinculado, sin ningún otro aviso de permisos, puede ejecutar comandos de shell, tocar la pantalla, concederse el derecho a cambiar ajustes protegidos para poder volver a activar su acceso de accesibilidad, y mantener ADB a la escucha en un puerto fijo que retransmite a sus operadores. Ejecuta scrcpy, una herramienta de código abierto para duplicar la pantalla, a través de ese canal, y transmite la pantalla en directo sin el cuadro de consentimiento habitual ni el icono de grabación. Acepta más de 100 órdenes, como hacer fotos, grabar el micrófono, seguir la ubicación, registrar las pulsaciones de teclas y capturar el PIN o el patrón de la pantalla de bloqueo. Recoge las contraseñas escritas en las apps y puede mostrar páginas de phishing. Se resiste a ser eliminado obteniendo derechos de administrador del dispositivo y usando el servicio de accesibilidad para cancelar los intentos de desinstalación, y reproduce un sonido silencioso para que Android lo mantenga en funcionamiento.

## A quién afecta

Los teléfonos Android en los que un usuario instaló la app falsa de Chrome y le concedió el servicio de accesibilidad. ESET lo encontró en Rumanía y los Emiratos; ESET dice que, dada su variedad de idiomas y versiones de interfaz, ningún país ni gran marca queda fuera de su alcance.

## Qué se puede hacer

ESET dice que TZRat nunca ha estado en Google Play, y que Google Play Protect, activado por defecto en los dispositivos Android con los servicios de Google Play, protege frente a las versiones conocidas. Si la vinculación tuvo éxito, aparece un dispositivo llamado tz-admin@android en Ajustes, «Opciones para desarrolladores», «Depuración inalámbrica», «Dispositivos vinculados». The Hacker News señala que, al no haber pruebas de que TZRat estuviera nunca en Google Play, se engaña a los usuarios para que lo instalen desde otros sitios, por ejemplo mediante phishing por SMS, anuncios maliciosos o ingeniería social, y que no se sabe exactamente cómo se distribuye.

## Qué se discute o no se sabe

ESET no ha averiguado cómo se distribuye TZRat. Lo atribuye con confianza media a un grupo de habla china, por las cadenas de texto en chino del código y del panel de administración. El código menciona «Tianze Technology», una empresa real que no parece vender apps de Android; ESET dice que los operadores pueden estar usando su nombre. Paneles de administración de TZRat y un panel de administración de DarkSword, una cadena de exploits para iOS que usan varios grupos, estuvieron alojados en la misma dirección IP en puertos distintos a mediados de 2026, pero ESET no encontró pruebas sólidas de un vínculo. ESET cree que el servidor puede usar IA para guiar al malware por pantallas desconocidas, pero no tiene pruebas de ello.

## Fuentes

- ESET, [Silent takeover: New Android malware secretly streams screens](https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/), 1 de diciembre de 2026.
- The Hacker News, [New TZRat Android Malware Silently Hijacks Phones and Streams Victims' Screens](https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html), 2 de diciembre de 2026.
