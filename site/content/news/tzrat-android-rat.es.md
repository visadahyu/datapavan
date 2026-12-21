---
title: "ESET descubre TZRat, un malware para Android que se hace pasar por Chrome y transmite la pantalla sin el consentimiento habitual"
date: 2026-12-01
categories: ["malware"]
params:
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/silent-takeover-new-android-malware-secretly-streams-screens/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/new-tzrat-android-malware-silently.html"
  what: "ESET encontró TZRat, un malware que se hace pasar por el navegador Chrome, en teléfonos de Rumanía y los Emiratos Árabes Unidos en septiembre y octubre de 2026. Mediante el servicio de accesibilidad activa «Opciones para desarrolladores» y «Depuración inalámbrica», lee en pantalla el código de vinculación y vincula el teléfono consigo mismo. Después puede ejecutar comandos como el shell del sistema y transmitir la pantalla con la herramienta scrcpy, sin aviso de captura de pantalla ni icono, y registra lo que se teclea y el PIN o el patrón de bloqueo."
  why: "Una vez hecha la vinculación, no aparece ninguna otra solicitud de permiso. Si la vinculación tiene éxito, un dispositivo llamado tz-admin@android aparece en los ajustes de «Depuración inalámbrica» del teléfono."
  disputed: "Se desconoce cómo llega TZRat a los teléfonos. ESET no encontró rastro de él en Google Play y lo atribuye con confianza media a un grupo de habla china; el nombre Tianze Technology de su código pertenece a una empresa real cuyo nombre quizá se haya tomado prestado. Paneles de control de TZRat y del kit de exploits para iOS DarkSword estuvieron alojados en la misma dirección IP, pero ESET dice que no encontró pruebas sólidas de una relación entre ambos."
---
