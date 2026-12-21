---
title: "Laboratorio de Datapavan: Pars VPN ejecutaba en el teléfono un proxy abierto, sin contraseña, mientras estaba conectado"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/pars-vpn-open-proxy.md"
  source2: "Google Play"
  link2: "https://play.google.com/store/apps/details?id=com.everythingStudio.parsVpn"
  what: "Mientras Pars VPN 1.11.1, que figura en Google Play como Iran IP Connect, estaba conectado, ejecutaba en el teléfono un proxy que aceptaba SOCKS5 y HTTP sobre TCP, y SOCKS5 sobre UDP, sin contraseña. Datapavan lo encontró en su propio teléfono con Android 11 el 12 de noviembre de 2026 y lo comunicó a Google Play el 19 de diciembre. La versión 1.11.4, actualizada el 16 de diciembre, no se probó."
  why: "Otras apps del teléfono podrían enviar su tráfico por el servidor de Pars VPN sin preguntarte y saber, por el puerto abierto, que la VPN está activa. Una app con acceso a internet puede llegar a un puerto así, pero el laboratorio hizo la prueba desde el shell del propio teléfono, no desde una segunda app, y no comprobó si por él queda expuesto algo más. Mientras no se conozca una versión corregida, conéctate solo mientras usas la app que lo necesita, desconéctate después e instala apps solo de fuentes en las que confíes."
  disputed: "No se avisó antes al fabricante: no se pudo identificar al propietario de la app, así que el aviso fue a Google Play. El fabricante no ha hecho comentarios públicos."
---
