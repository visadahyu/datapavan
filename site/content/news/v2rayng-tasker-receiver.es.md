---
title: "El código de v2rayNG sigue permitiendo que cualquier app del teléfono detenga o inicie su VPN, después de que su creador rechazara una corrección propuesta"
date: 2026-12-19
categories: ["own-findings", "vpns", "flaws"]
params:
  head: "El código de v2rayNG deja que cualquier app detenga su VPN"
  source: "Datapavan"
  link: "https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md"
  source2: "v2rayNG en GitHub"
  link2: "https://github.com/2dust/v2rayNG/pull/6206"
  what: "El receptor de v2rayNG para Tasker, una app de automatización, está abierto a todas las apps del teléfono y no pide ningún permiso, así que, según su código, cualquier app instalada puede apagar o encender la VPN de v2rayNG. Datapavan leyó el 19 de diciembre el código fuente público del creador: el código más reciente, la versión preliminar 2.4.7 del 18 de diciembre, y la última versión completa, la 2.3.15, todavía lo tienen. Una pull request que habría permitido a los usuarios elegir qué apps pueden controlarlo se abrió en septiembre y se cerró sin fusionarse el 28 de noviembre."
  why: "Si otra app apaga la VPN, tus apps se conectan sin ella, salvo que esté activado el ajuste de Android «Bloquear conexiones sin VPN». Lo que puedes hacer es activar «VPN siempre activada» y ese ajuste para v2rayNG, e instalar apps solo de fuentes en las que confíes. El efecto se leyó en el código, no se probó en un teléfono."
  disputed: "El creador, 2dust, respondió en septiembre que el cambio añadiría una restricción no deseada, que pocos usuarios usan la automatización y que los usuarios que no lo entendieran se quedarían sin poder usarla. El autor de la pull request escribió, citando un informe confidencial de fuente no revelada, que dos apps vinculadas al gobierno en Rusia ya usan la orden de detención; Datapavan no ha visto pruebas de ello."
---

## Contexto

v2rayNG, del desarrollador 2dust, es un cliente de V2Ray de código abierto para Android que admite los núcleos Xray y v2fly, publicado en GitHub. Como muchas apps, se puede controlar mediante apps de automatización como Tasker, a través de un «receptor»: una parte de la app que acepta mensajes, llamados broadcasts, de otras apps. Android permite a una app declarar ese receptor abierto a todas las apps, o exigir un permiso para que solo puedan usarlo las apps elegidas.

## Qué pasó

El 7 de septiembre de 2026, un colaborador abrió la pull request #6206 en el repositorio de v2rayNG. Decía que el receptor Locale/Tasker exportado acepta órdenes de inicio y parada de otras apps instaladas sin autorización, así que una app ajena puede detener la VPN del usuario, y proponía un ajuste, desactivado por defecto, para elegir qué apps de automatización pueden controlar v2rayNG. El 11 de septiembre, 2dust respondió en chino; según la lectura del proyecto: gracias, pero aunque el cambio es por seguridad, añade una restricción artificial que no se desea; pocos usuarios usan la automatización, y el cambio dejaría a los usuarios que no lo entiendan sin poder usarla. 2dust cerró la pull request sin fusionarla el 28 de noviembre de 2026.

Como el fallo ya era público junto con la respuesta del creador, según las reglas del proyecto (ADR 0064) no hacía falta un aviso privado. El 19 de diciembre de 2026, Datapavan leyó el código fuente público del creador a través de la API de GitHub: el código más reciente, el commit c149b06 del 18 de diciembre, la versión preliminar 2.4.7, y la última versión completa, la 2.3.15 del 1 de noviembre de 2026. Encontró lo siguiente:

- El manifiesto de la app declara el receptor com.v2ray.ang.receiver.TaskerReceiver como exportado, para la acción del complemento Locale/Tasker, sin ningún permiso.
- El receptor lee un interruptor y un perfil del broadcast. Con el interruptor apagado, detiene el servicio de v2rayNG; encendido, inicia el perfil seleccionado, u otro perfil guardado indicado por su identificador. No comprueba quién envió el broadcast.
- La versión 2.3.15 lo declara de la misma manera; el proyecto también había leído en noviembre el manifiesto distribuido de la versión 2.3.14, con el mismo resultado.

Así que, según el código, cualquier app instalada en el teléfono, sin ningún permiso propio, puede enviar ese broadcast y apagar, o encender, la VPN de v2rayNG. Esto se leyó en el código fuente, no se probó en un teléfono.

## A quién afecta

Los usuarios de v2rayNG en Android, en las versiones leídas, y posiblemente las bifurcaciones que llevan el mismo receptor, que no se comprobaron. Si otra app apaga la VPN, las apps del usuario se conectan entonces directamente, sin la VPN, salvo que el ajuste de Android «Bloquear conexiones sin VPN» se lo impida. Otra app también podría iniciar la VPN, o cambiarla a otro perfil guardado si conoce el identificador de ese perfil.

## Qué se puede hacer

La página de hallazgos del proyecto sugiere: en los ajustes de VPN de Android (en muchos teléfonos Red, luego VPN, luego el engranaje junto a v2rayNG; el lugar varía según el fabricante), activa «VPN siempre activada» y «Bloquear conexiones sin VPN», que Android creó para que las apps no puedan conectarse mientras no haya una VPN activa; fíjate en el icono de la llave de la VPN y en la notificación de v2rayNG, porque si desaparecen la VPN está apagada; e instala apps solo de fuentes en las que confíes. No se probó si el ajuste de bloqueo se mantiene cuando v2rayNG se detiene de esta forma.

## Qué se discute o no se sabe

El creador considera la restricción no deseada, como se ha dicho. El autor de la pull request escribió que un informe confidencial, de fuente no revelada, dice que dos apps vinculadas al gobierno en Rusia ya detectan v2rayNG y le envían la orden de parada; la propia pull request dice que su reproducción muestra el mecanismo, no quién lo usa. Datapavan no ha visto pruebas de ese uso. Sin comprobar: el efecto en un teléfono, si «iniciar» funciona en segundo plano en Android 12 y posteriores, y las bifurcaciones de v2rayNG. Un informe aparte sobre otro componente exportado, la incidencia #6231, se cerró como no planificado el 7 de diciembre de 2026.

## Fuentes

- Datapavan, [v2rayNG: in its source, any app on the phone can stop or start its VPN through its Tasker receiver](https://github.com/visadahyu/datapavan/blob/main/docs/findings/v2rayng-tasker-receiver.md), 19 de diciembre de 2026.
- v2rayNG en GitHub, [pull request #6206: Add per-app access control for remote automation](https://github.com/2dust/v2rayNG/pull/6206), abierta el 7 de septiembre de 2026 y cerrada el 28 de noviembre de 2026.
- v2rayNG en GitHub, [el código del receptor en el commit c149b06](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/java/com/v2ray/ang/receiver/TaskerReceiver.kt#L21-L41) y [su declaración en el manifiesto](https://github.com/2dust/v2rayNG/blob/c149b06cdcc7b548e83e2146be3cf268db8442b0/V2rayNG/app/src/main/AndroidManifest.xml#L393-L401).
- Datapavan, [ADR 0064: Findings in other makers' apps](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0064-findings-in-other-makers-apps.md), 19 de diciembre de 2026.
