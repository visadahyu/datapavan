---
title: "Laboratorio de Datapavan: Pars VPN dejaba que cualquier app del teléfono usara su conexión sin contraseña"
date: 2026-12-19
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Mientras Pars VPN 1.11.1, que figura en Google Play como Iran IP Connect, estaba conectado, ejecutaba en el teléfono un proxy que aceptaba SOCKS5 y HTTP sobre TCP, y SOCKS5 sobre UDP, sin contraseña. Datapavan lo encontró en su propio teléfono con Android 11 el 12 de noviembre de 2026 y lo comunicó a Google Play el 19 de diciembre. La versión 1.11.4, en la ficha desde el 16 de diciembre, no se probó."
  why: "Cualquier otra app del teléfono puede enviar su tráfico por el servidor de Pars VPN sin preguntarte y saber que la VPN está activa; hasta donde se probó, no puede leer así tus mensajes ni tus archivos. Mientras no se conozca una versión corregida, conéctate solo mientras usas la app que lo necesita, desconéctate después e instala apps solo de fuentes en las que confíes."
  disputed: "No se avisó antes al fabricante: no se pudo verificar quién publica la app, y no se puede descartar que el proxy sea deliberado. El fabricante no ha hecho comentarios públicos."
---
