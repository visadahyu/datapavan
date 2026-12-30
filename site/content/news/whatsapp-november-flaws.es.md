---
title: "WhatsApp corrige tres fallos; uno de la app para Android pudo usarse con mensajes de estafa"
date: 2026-11-20
categories: ["flaws"]
params:
  head: "WhatsApp corrige tres fallos; uno quizá usado en estafas"
  source: "WhatsApp"
  link: "https://www.whatsapp.com/security/advisories/2026"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html"
  what: "El aviso de seguridad de noviembre de WhatsApp enumera tres fallos. En WhatsApp y WhatsApp Business para Android anteriores a la 2.26.17.4, una respuesta manipulada a un anuncio, mostrada en un chat, podía hacer que el teléfono cargara contenido desde el servidor de un atacante y revelara así su dirección IP. Otro fallo de Android, corregido en la 2.26.35.74, permitía que un mensaje manipulado enviado desde un cliente no oficial borrara archivos locales de WhatsApp al tocarlo. El tercero afectaba a cómo las apps comprueban los servidores de Meta AI."
  why: "WhatsApp describe que el primer fallo actuaba cuando el mensaje se mostraba en un chat, y no menciona que hubiera que tocarlo. La agencia estadounidense CISA lo añadió a su lista de fallos explotados el 9 de diciembre, y WhatsApp aconseja mantener la app actualizada."
  disputed: "WhatsApp usa términos cautelosos: el fallo pudo haberse aprovechado con mensajes de spam. Un portavoz dijo que cree que un estafador lo usó para que sus mensajes de estafa parecieran más creíbles, sin decir a cuántas personas se dirigió ni con qué éxito. WhatsApp dice que no vio indicios de que se explotaran los otros dos fallos."
---

## Contexto

WhatsApp publica avisos de seguridad que enumeran los fallos corregidos por número CVE, con las versiones de la app afectadas. Los anuncios «Click to WhatsApp» permiten a las empresas iniciar un chat con una persona desde un anuncio; las respuestas a esos anuncios aparecen en un hilo de chat. Una dirección IP puede revelar la ubicación aproximada y la red de una persona.

## Qué pasó

La página de avisos de WhatsApp de 2026 enumera tres fallos bajo un «November Update»; la página no indica el día, y The Hacker News informó sobre ellos el 20 de noviembre de 2026.

- **CVE-2026-23871.** En WhatsApp para Android y WhatsApp Business para Android anteriores a la 2.26.17.4, los enlaces de respuesta a anuncios no se comprobaban del todo. Si un atacante enviaba contenido multimedia desde un servidor que controlaba cuando se procesaba y mostraba en un chat un mensaje manipulado de respuesta a un anuncio Click to WhatsApp, el teléfono del objetivo podía revelar su dirección IP al atacante. Lo encontró el propio equipo de seguridad de WhatsApp. The Hacker News le da una puntuación CVSS de 3,5.
- **CVE-2026-102769.** En WhatsApp para Android anterior a la 2.26.35.74, tocar un mensaje de «detalles del pedido» manipulado y enviado desde un cliente no oficial podía desencadenar una inyección SQL que borraba archivos de WhatsApp guardados en el teléfono. Si el usuario estaba en línea cuando llegó el mensaje, también podía filtrar un bit de información sobre la base de datos de chats mediante un canal lateral de tiempo. Lo comunicó un investigador externo a través del programa de recompensas por errores de Meta.
- **CVE-2026-44908.** Las apps no comprobaban correctamente la cadena de certificados en el verificador de los servidores de computación confidencial de Meta AI, así que alguien dentro de la infraestructura de Meta podría haber eludido la raíz de confianza de hardware. Afectaba a WhatsApp para iOS anterior a la 2.26.24.72, WhatsApp Business para iOS y WhatsApp para Mac anteriores a la 2.26.23.72, WhatsApp para Android anterior a la 2.26.23.74 y WhatsApp Business para Android anterior a la 2.26.23.70. Lo encontraron investigadores internos de Meta.

El 9 de diciembre de 2026, la Agencia de Ciberseguridad y Seguridad de las Infraestructuras de Estados Unidos (CISA) añadió CVE-2026-23871 a su catálogo de vulnerabilidades explotadas conocidas, y dio a las agencias civiles federales de EE. UU. hasta el 23 de diciembre para aplicar la corrección.

## A quién afecta

Los usuarios de WhatsApp y WhatsApp Business en Android con versiones anteriores a las corregidas indicadas arriba, para los dos primeros fallos; y los usuarios de WhatsApp en iOS, Mac y Android con versiones anteriores a las indicadas, para el tercero.

## Qué se puede hacer

WhatsApp aconseja a los usuarios mantener actualizados sus apps y dispositivos. En Android, el fallo de las respuestas a anuncios está corregido desde la versión 2.26.17.4 y el de los «detalles del pedido» desde la 2.26.35.74. La descripción de WhatsApp del fallo de las respuestas a anuncios dice que actuaba cuando el mensaje se procesaba y mostraba en un chat, y no menciona ningún toque.

## Qué se discute o no se sabe

La redacción de WhatsApp sobre el fallo de las respuestas a anuncios es cautelosa: «puede haberse aprovechado junto con determinados mensajes de spam». Un portavoz dijo a The Hacker News que el fallo se encontró mientras se desarticulaba una campaña de estafa y que «creemos que un estafador lo usaba para que su mensaje de estafa pareciera más creíble». WhatsApp no dijo qué alcance tuvo la actividad ni si tuvo éxito. Sobre el fallo de los «detalles del pedido», WhatsApp dice que no ha visto pruebas de explotación en ataques reales. Sobre el fallo de Meta AI, dice que cualquier certificado falsificado habría tenido que publicarse antes en un registro de transparencia de terceros, y que el registro confirma que no hubo explotación.

## Fuentes

- WhatsApp, [WhatsApp Security Advisories 2026](https://www.whatsapp.com/security/advisories/2026), November Update.
- The Hacker News, [WhatsApp Patches 3 Security Flaws, Including Android Bug Suspected of Use in Scams](https://thehackernews.com/2026/11/whatsapp-patches-3-security-flaws.html), 20 de noviembre de 2026, actualizado después del 9 de diciembre de 2026.
