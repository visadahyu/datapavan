---
title: "WhatsApp avisa a unas 90 personas sobre el software espía de Paragon; hallan rastros en teléfonos Android"
date: 2025-01-31
categories: ["spyware"]
params:
  head: "WhatsApp avisa a unas 90 personas: software espía de Paragon"
  source: "Citizen Lab"
  link: "https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html"
  what: "WhatsApp notificó a unas 90 cuentas que creía que habían sido objetivo de Graphite, de Paragon, entre ellas las de periodistas y miembros de la sociedad civil, tras frenar un ataque que no necesitaba ningún toque. Citizen Lab informó más tarde de indicios de infección en teléfonos Android en Italia."
  why: "Citizen Lab señala que los registros de Android son esporádicos, así que no encontrar rastros no prueba que un teléfono nunca haya estado infectado."
  disputed: "El presidente de Paragon dijo que el resumen de Citizen Lab tenía varias inexactitudes, sin precisarlas. El Gobierno de Italia primero negó tener conocimiento, luego confirmó que era cliente de Paragon y que su servicio de inteligencia había usado Graphite, y negó haber tenido como objetivo a periodistas."
---

## Contexto

Paragon Solutions se fundó en Israel en 2019 y vende a gobiernos un software espía llamado Graphite. Se presenta como distinta de proveedores como NSO Group, con salvaguardas contra el abuso; un alto directivo dijo en 2021 que solo vendería a gobiernos que respeten los derechos fundamentales, señala Citizen Lab. En diciembre de 2024 la compró el grupo inversor estadounidense AE Industrial Partners, informa The Hacker News.

## Qué pasó

Citizen Lab cartografió una infraestructura de servidores que atribuye a Graphite y compartió los detalles con Meta, que dijo que fueron clave para su investigación. WhatsApp encontró y detuvo entonces un exploit de Paragon que no necesitaba ninguna acción del objetivo. The Hacker News informa de que WhatsApp neutralizó el ataque en diciembre de 2024 y de que se sospechaba que incluía un archivo PDF manipulado enviado a personas añadidas a grupos de WhatsApp. El 31 de enero de 2025, WhatsApp avisó a unas 90 cuentas que creía atacadas, entre ellas periodistas y miembros de la sociedad civil, en más de dos docenas de países, y envió a Paragon un requerimiento de cese.

El 19 de marzo de 2025, Citizen Lab publicó «Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations». Analizó los teléfonos Android de tres personas en Italia que habían recibido el aviso de WhatsApp: un periodista y dos personas de una organización que rescata a migrantes en el mar. Con una huella forense de Android que llama BIGPRETZEL, y que WhatsApp confirmó que cree asociada a Paragon, Citizen Lab encontró indicios de infección en dos de los tres teléfonos. En uno, el software espía estuvo en funcionamiento en varias fechas entre el 22 de diciembre de 2024 y el 31 de enero de 2025, y también había infectado otras dos apps, entre ellas una app de mensajería popular. El informe identifica además presuntos despliegues de Graphite en Australia, Canadá, Chipre, Dinamarca, Israel y Singapur, y posibles vínculos con la Policía Provincial de Ontario, en Canadá.

## A quién afecta

Los usuarios de WhatsApp a los que avisó WhatsApp, en muchos países; el gobierno italiano dijo que siete ciudadanos italianos estaban entre ellos y que los números de teléfono atacados estaban vinculados a varios países europeos. Los hallazgos forenses de Citizen Lab se refieren a teléfonos Android en Italia. También analizó el iPhone de una persona que trabaja estrechamente con los objetivos italianos, que había recibido una notificación de amenaza de Apple, y encontró un intento en junio de 2024 de infectarlo con un software espía nuevo, que Apple dijo haber parcheado en iOS 18; no está establecido que ese intento fuera de Paragon.

## Qué se puede hacer

WhatsApp avisó a los usuarios afectados y les dio información sobre cómo protegerse, informa The Hacker News. Citizen Lab ofreció a las personas de la sociedad civil avisadas un análisis forense voluntario. Citizen Lab advierte de que los registros de Android son esporádicos: no encontrar la huella BIGPRETZEL en un teléfono no demuestra que no haya sido hackeado, porque los registros pertinentes pueden no haberse capturado o haberse sobrescrito.

## Qué se discute o no se sabe

El presidente ejecutivo de Paragon dijo a Citizen Lab que el resumen de su informe contenía «varias inexactitudes», pero no dijo cuáles, ni siquiera cuando se le preguntó. El gobierno de Italia negó primero tener conocimiento, el 6 de febrero de 2025. El 12 de febrero, un ministro confirmó que el gobierno era cliente de Paragon, y el director del servicio de inteligencia exterior AISE dijo a una comisión parlamentaria que su agencia había usado Graphite, aunque negó haber espiado a periodistas y activistas. El gobierno dijo después que había suspendido el uso de común acuerdo con Paragon a la espera de una investigación. No se sabe quién llevó a cabo los ataques contra las personas avisadas ni cuánto duró la campaña.

## Fuentes

- Citizen Lab, [Virtue or Vice? A First Look at Paragon's Proliferating Spyware Operations](https://citizenlab.ca/2025/03/a-first-look-at-paragons-proliferating-spyware-operations/), 19 de marzo de 2025.
- The Hacker News, [Meta Confirms Zero-Click WhatsApp Spyware Attack Targeting 90 Journalists, Activists](https://thehackernews.com/2025/02/meta-confirms-zero-click-whatsapp.html), 1 de febrero de 2025, actualizado.
