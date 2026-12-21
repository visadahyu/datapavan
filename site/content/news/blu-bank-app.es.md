---
title: "Laboratorio de Datapavan: la app bancaria Blu leyó el portapapeles al abrirse y contactó con dos servicios de marketing"
date: 2026-12-19
categories: ["own-findings", "data"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md"
  source2: "Cafe Bazaar"
  link2: "https://cafebazaar.ir/app/com.samanpr.blu"
  what: "En el teléfono propio del proyecto, con Android 11, la versión 3.11.0.40 de Blu, la app del banco digital de Bank Saman, leyó el portapapeles al abrirse; Android 11 no muestra ningún aviso de ello. Mientras se usaba, se conectó a WebEngage, un servicio de analítica de marketing, y a AdTrace, un servicio de atribución de instalaciones, además de al servidor del propio banco. Su versión publicada también lleva servidores de desarrollo y de pruebas y un ajuste de informes de fallos que apunta a un servidor de desarrollo, y su código puede leer identificadores del dispositivo, la ubicación y los contactos, y comprueba si hay root, VPN, emuladores y servicios de accesibilidad. Estos últimos puntos se leyeron en su código, no se vieron en funcionamiento."
  why: "Puede leer cualquier cosa copiada antes de abrir la app, como una contraseña o un código de un solo uso, y Android 11 y las versiones anteriores no lo avisan. Vaciar el portapapeles antes de abrirla y mantener denegados la ubicación y los contactos limitan lo que puede obtener; restablecer el ID de publicidad limita lo que los servicios de publicidad y marketing pueden vincular entre apps."
  disputed: "No se preguntó al banco, como indica la norma publicada de Datapavan sobre el comportamiento propio de una app. La prueba abarca una versión en un teléfono el 12 de noviembre de 2026; la versión actual, la 3.12.0.43, no se probó."
---
