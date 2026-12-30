---
title: "El Parlamento Europeo debate sobre software espía distribuido mediante anuncios dirigidos, tras el informe AdFection de Citizen Lab"
date: 2026-12-17
categories: ["spyware", "data"]
params:
  head: "Software espía en anuncios: debate en el Parlamento Europeo"
  source: "European Parliament"
  link: "https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today"
  source2: "Citizen Lab"
  link2: "https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/"
  what: "Citizen Lab informó en octubre de que Discover-Tech, una empresa publicitaria israelí, operaba una plataforma que permitía a fabricantes de software espía elegir a una persona por su ID de publicidad o su dirección IP e infectar el dispositivo en el momento en que se mostraba un anuncio, sin tocar nada. Vinculó ataques de 2024 y 2025 contra al menos 45 dispositivos de Al Jazeera con el software espía de Candiru distribuido de esta forma. De marzo a junio de 2026, los anuncios de la empresa con su script de ataque se mostraron en 75 373 apps de Android e iOS y en 120 768 sitios web. El 17 de diciembre, el Parlamento Europeo debatió las recientes revelaciones sobre publicidad digital usada para distribuir software espía sin clic."
  why: "La mayoría de quienes vieron estos anuncios no habían sido seleccionados y no recibieron código de ataque, pero los anuncios enviaron igualmente datos sobre su dispositivo a la empresa. Citizen Lab aconseja restablecer el ID de publicidad del teléfono, desactivar el seguimiento publicitario y bloquear los anuncios."
  disputed: "Discover-Tech y Candiru no respondieron a Citizen Lab. Los anuncios también llegaron a redes de la OTAN, las Naciones Unidas e instituciones de la UE, pero según Citizen Lab un anuncio mostrado allí no confirma por sí solo un ataque dirigido ni una infección."
---

## Contexto

Cuando una app o un sitio web muestra un anuncio, el anuncio suele elegirse en una subasta en tiempo real. El código publicitario de la app comparte datos sobre el usuario y el dispositivo, como identificadores publicitarios, ubicación y dirección IP, para que los compradores decidan si pujan. Citizen Lab explica que este sistema está diseñado para que los compradores puedan dirigirse a una sola persona por su identificador publicitario móvil, un identificador de cookie o una dirección IP, y que un anuncio puede llevar código que se ejecuta dentro de la app o del navegador mientras se muestra.

## Qué pasó

El 15 de octubre de 2026, Citizen Lab, de la Universidad de Toronto, publicó un informe sobre Discover-Tech, una empresa con sede en Israel que se presenta como empresa de publicidad. Citizen Lab descubrió que la empresa gestiona una plataforma llamada Controlium que permite a sus clientes elegir a una persona por su identificador publicitario, el identificador del navegador o la dirección IP, y luego perfilar el dispositivo o infectarlo automáticamente cuando se muestra un anuncio. Citizen Lab llama a este tipo de ataque AdFection. Describe el informe como la primera confirmación técnica pública de un ataque de software espía sin clic entregado mediante anuncios dirigidos.

Muchos anuncios de la empresa llevaban un script que, al mostrarse el anuncio, contactaba con un servidor de Discover-Tech y enviaba los identificadores publicitarios del usuario. El servidor decidía si ese dispositivo debía recibir código. Para la mayoría de los espectadores no devolvía nada.

En 2024 y 2025, al menos 45 dispositivos de la cadena de noticias Al Jazeera fueron objetivo de ataques que Citizen Lab vincula con alta confianza al software espía de Candiru entregado a través de los anuncios de Discover-Tech. Los registros de red de Al Jazeera mostraron que cada dispositivo infectado contactaba primero con los servidores de Discover-Tech, luego con un servidor de comprobación de Candiru y después con un servidor de mando de Candiru. La muestra de software espía recuperada de uno de los dispositivos era un archivo de Windows. Candiru se ha rebautizado desde entonces como Integrity Labs.

Citizen Lab analizó además casi cuatro mil millones de registros de pujas que un servidor de Discover-Tech dejó abiertos a cualquiera. De marzo a junio de 2026, los anuncios con el script de ataque se mostraron a usuarios de 75 373 apps de Android e iOS y a visitantes de 120 768 sitios web. Citizen Lab constató que Discover-Tech figuraba como proveedor aprobado de Google y de la asociación del sector IAB Europe, y que ambos la retiraron a principios de octubre de 2026; Google también le cortó el acceso a sus plataformas de intercambio de anuncios.

El 17 de diciembre de 2026, el Parlamento Europeo celebró un debate en el pleno, con el vicepresidente ejecutivo de la Comisión Stéphane Séjourné, sobre las «recientes revelaciones sobre el uso de la publicidad digital como arma para el software espía sin clic». EU Perspectives informó de que él dijo que la información, de ser correcta, sería muy preocupante, pero que corresponde a las autoridades nacionales investigarla.

## A quién afecta

Los anuncios aparecieron en apps de Android e iOS de muchos tipos, como reproductores multimedia, una app de mensajería, juegos y apps del tiempo y de correo electrónico, y en sitios de noticias y otros sitios web de muchos países. Citizen Lab dice que las apps de iOS mostraron menos de estos anuncios que las de Android. Sus datos muestran anuncios mostrados en las redes de la OTAN, las Naciones Unidas, el Parlamento Europeo, la Comisión Europea y la Secretaría General del Consejo de la UE, y de ministerios, fuerzas armadas y operadores de infraestructuras de varios países.

## Qué se puede hacer

Citizen Lab enumera pasos que reducen parte de este riesgo: restablecer con regularidad el identificador publicitario del teléfono, desactivar el seguimiento publicitario y usar las opciones de exclusión de las apps; usar una extensión de bloqueo de anuncios de confianza en el navegador y considerar un navegador que bloquee el seguimiento; y considerar el bloqueo de anuncios para toda la red, por ejemplo en un router doméstico. Recomienda ayuda experta para quien corra un riesgo mayor por quién es o por lo que hace.

## Qué se discute o no se sabe

Discover-Tech, Candiru (Integrity Labs) y varias otras empresas mencionadas en el informe no respondieron a las solicitudes de comentarios de Citizen Lab en el plazo dado. Citizen Lab dice que un anuncio mostrado en una red sensible no confirma por sí solo un ataque dirigido ni una infección, y que su visión abarca solo una de las plataformas publicitarias de la empresa durante un periodo limitado. No se sabe cuántas personas se infectaron realmente.

## Fuentes

- European Parliament, [EP Today](https://www.europarl.europa.eu/news/en/press-room/20261210IPR49324/ep-today), 17 de diciembre de 2026.
- Citizen Lab, [Exposing AdFection: How Discover-Tech Turned Targeted Ads Into a Pipeline for Zero-Click Mercenary Spyware](https://citizenlab.ca/research/how-discover-tech-turned-targeted-ads-into-a-pipeline-for-spyware/) (informe 195), 15 de octubre de 2026.
- EU Perspectives, [Spyware adverts put Israel's EU data privileges under fire](https://euperspectives.eu/2026/12/european-lawmakers-demand-action-as-online-ads-becomes-a-weapon-for-spyware/), 18 de diciembre de 2026.
