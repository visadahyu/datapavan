---
title: "El código de v2rayNG sigue permitiendo que cualquier app del teléfono detenga o inicie su VPN, después de que su creador rechazara una corrección propuesta"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG en GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "El receptor de v2rayNG para Tasker, una app de automatización, está abierto a todas las apps del teléfono y no pide ningún permiso, así que, según su código, cualquier app instalada puede apagar o encender la VPN de v2rayNG. Datapavan leyó el 19 de diciembre el código fuente público del creador: el código más reciente, la versión preliminar 2.4.7 del 18 de diciembre, y la última versión completa, la 2.3.15, todavía lo tienen. Una pull request que habría permitido a los usuarios elegir qué apps pueden controlarlo se abrió en septiembre y se cerró sin fusionarse el 28 de noviembre."
  why: "Si otra app apaga la VPN, tus apps se conectan sin ella, salvo que esté activado el ajuste de Android «Bloquear conexiones sin VPN». Lo que puedes hacer es activar «VPN siempre activada» y ese ajuste para v2rayNG, e instalar apps solo de fuentes en las que confíes. El efecto se leyó en el código, no se probó en un teléfono."
  disputed: "El creador, 2dust, respondió en septiembre que el cambio añadiría una restricción no deseada, que pocos usuarios usan la automatización y que los usuarios que no lo entendieran se quedarían sin poder usarla. El autor de la pull request escribió, citando un informe confidencial de fuente no revelada, que dos apps vinculadas al gobierno en Rusia ya usan la orden de detención; Datapavan no ha visto pruebas de ello."
---
