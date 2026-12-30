---
title: "Las apps de Facebook, Instagram y Yandex vincularon la navegación web a los usuarios mediante un canal local"
date: 2025-06-03
categories: ["data"]
params:
  head: "Apps de Meta y Yandex vinculaban la navegación a usuarios"
  source: "Local Mess researchers (IMDEA Networks, KU Leuven, Radboud University)"
  link: "https://localmess.github.io/"
  source2: "Privacy International"
  link2: "https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model"
  what: "Unos investigadores encontraron scripts de Meta y Yandex en sitios web que pasaban identificadores a las apps de Android de esas empresas a través de los propios puertos locales del teléfono, lo que vinculaba las visitas web al usuario, incluso en modo Incógnito. Ambas pararon tras la divulgación de junio de 2025, según los investigadores."
  why: "No hacía falta ningún permiso de Android, así que nada en las pantallas de permisos del teléfono mostraba este vínculo."
  disputed: "Meta dijo que estaba en conversaciones con Google sobre un posible malentendido acerca de cómo se aplican las políticas de Google; no dio otra explicación. En las fuentes leídas no se encontró ninguna respuesta pública de Yandex."
---

## Contexto

Los sitios web suelen incluir scripts de seguimiento de grandes empresas, como Meta Pixel y Yandex Metrica, para medir visitas y anuncios. Por sí solos, estos scripts ven un navegador, no a una persona conocida: la cookie _fbp de Meta, por ejemplo, es distinta en cada sitio. Android permite que cualquier app con acceso a internet escuche en «localhost», la dirección de red interna del teléfono, y los navegadores del mismo teléfono pueden llegar a ella sin preguntar al usuario.

## Qué pasó

El 3 de junio de 2025, investigadores de IMDEA Networks, la KU Leuven y la Universidad de Radboud publicaron «Local Mess». Descubrieron que las apps de Facebook e Instagram de Meta y varias apps de Yandex, entre ellas Maps, Navigator, Browser y Search, escuchaban en silencio en puertos locales fijos. Cuando el usuario visitaba después en un navegador móvil un sitio web con Meta Pixel o Yandex Metrica, el script pasaba identificadores a la app a través de esos puertos.

En el caso de Meta, el Pixel enviaba la cookie _fbp a la app de Facebook o Instagram, que la enviaba a Meta junto con los identificadores persistentes del usuario, vinculando la visita web a una cuenta con la sesión iniciada. En el caso de Yandex, la app devolvía al script el identificador publicitario de Android del teléfono y otros identificadores, que el script enviaba a los servidores de Yandex. Los investigadores sitúan el uso de este método por Yandex en 2017 y por Meta en septiembre de 2024.

Su rastreo de los 100 000 sitios web principales encontró Meta Pixel enviando a localhost en unos 15 700 sitios visitados desde Europa y 17 200 desde Estados Unidos, y Yandex Metrica en unos 1300. En la mayoría de esos sitios esto ocurría incluso sin aceptar las cookies. Los investigadores también mostraron que, como el método de Yandex usaba peticiones web simples, cualquier otra app que escuchara en los mismos puertos podía leer qué sitios visitaba el usuario; no encontraron ninguna otra app que lo hiciera.

El día de la publicación, los investigadores escribieron que el script Pixel de Meta había dejado de enviar a localhost y que su código se había eliminado casi por completo, y que Yandex también había parado. Su artículo revisado por pares fue aceptado en el 35.º USENIX Security Symposium, en 2026.

## A quién afecta

Los usuarios de Android que tenían instaladas las apps de Facebook, Instagram o las apps de Yandex mencionadas y visitaron sitios web con estos scripts. Los investigadores dicen que el método funcionaba incluso cuando el usuario no había iniciado sesión en el navegador, usaba el modo incógnito o borraba las cookies. En sus pruebas, Chrome y Edge se veían afectados por ambos métodos, Firefox por el de Yandex, DuckDuckGo mínimamente y Brave por ninguno. No encontraron pruebas de esto en iOS, aunque dicen que es técnicamente posible allí.

## Qué se puede hacer

Los investigadores dicen que los controles de permisos de Android, el modo incógnito, restablecer el identificador publicitario y borrar las cookies no detienen este método. Las correcciones vinieron de los fabricantes de navegadores tras la divulgación de los investigadores: Chrome 137, publicado el 26 de mayo de 2025, bloquea los puertos y la técnica que usaba Meta, al principio para una parte de los usuarios; Firefox 139 bloquea los puertos; DuckDuckGo modificó su lista de bloqueo; Brave ya pedía consentimiento antes del acceso a localhost. Usar un navegador actualizado con estas protecciones es el paso que describen las fuentes.

## Qué se discute o no se sabe

Meta entabló conversaciones con Google «para abordar un posible malentendido sobre la aplicación de sus políticas», según Privacy International, y retiró el código el día en que se publicó la investigación sin dar ninguna explicación. En las fuentes leídas no se encontró ninguna respuesta pública de Yandex. Los investigadores dicen que Meta y Yandex no publicaron ninguna documentación del método, y que Meta no dio ninguna explicación a los desarrolladores que preguntaron por él en sus foros en 2024. No se sabe por qué Meta paró el día de la publicación.

## Fuentes

- Investigadores de Local Mess (IMDEA Networks, KU Leuven, Radboud University), [Disclosure: Covert Web-to-App Tracking via Localhost on Android](https://localmess.github.io/), 3 de junio de 2025, con actualizaciones posteriores.
- Privacy International, [Meta and Yandex break security to save their business model](https://privacyinternational.org/long-read/5621/meta-and-yandex-break-security-save-their-business-model), 16 de julio de 2025.
