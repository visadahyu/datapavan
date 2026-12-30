---
title: "La app stalkerware Catwatchful expone datos de los teléfonos de 26 000 víctimas"
date: 2025-07-02
categories: ["spyware", "flaws"]
params:
  head: "El stalkerware Catwatchful expone datos de 26 000 víctimas"
  source: "TechCrunch"
  link: "https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/"
  source2: "Eric Daigle (the researcher)"
  link2: "https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/"
  what: "Un investigador encontró un fallo que exponía unas 62 000 credenciales de acceso de clientes de esta app oculta de Android, que obtiene fotos, mensajes, ubicación y audio en vivo. TechCrunch informó de datos de los teléfonos de unas 26 000 víctimas y la describió como al menos la quinta operación de software espía con una filtración de datos ese año."
  why: "Estas apps se ocultan en el teléfono, y los datos privados que obtienen pueden luego filtrarse desde los propios servidores del vendedor."
  disputed: "El vendedor la promociona como software de supervisión de menores. El operador no respondió a TechCrunch."
---

## Contexto

El stalkerware es software espía que alguien con acceso físico a un teléfono instala en él, a menudo para vigilar a su cónyuge o pareja sin su consentimiento. TechCrunch señala que estas apps están prohibidas en las tiendas de apps y que este tipo de vigilancia no consentida es ilegal. Catwatchful se presenta como una app de control parental, pero su propio sitio prometía que es «invisible» y que «no se puede detectar».

## Qué pasó

El 9 de junio de 2025, Eric Daigle, investigador de seguridad en Canadá, abrió una cuenta de prueba gratuita en Catwatchful y estudió cómo funcionaba su servicio. Las fotos, grabaciones de audio y otros datos de las víctimas se guardaban en Firebase, de Google, mientras que la información de las cuentas pasaba por una API web aparte del propio operador. Esa API tenía un fallo de inyección SQL. A través de él, Daigle pudo leer toda la tabla de clientes: las direcciones de correo electrónico y las contraseñas, guardadas en texto plano, de unas 62 000 cuentas de Catwatchful. Escribió que esto daba el control de todas las cuentas del servicio.

Pasó el hallazgo a TechCrunch. TechCrunch vio una copia de la base de datos de principios de junio que contenía direcciones de correo y contraseñas de más de 62 000 clientes y datos de los teléfonos de unos 26 000 dispositivos de víctimas, con algunos registros de 2018. Publicó su informe el 2 de julio de 2025, el mismo día que el artículo de Daigle, y calificó a Catwatchful como al menos la quinta operación de software espía de ese año cuyos datos se habían filtrado.

TechCrunch instaló el software espía en un dispositivo Android virtual sin datos reales y confirmó que los datos del teléfono se subían a una instancia de Firebase usada por la operación. Después de que TechCrunch entregara a Google copias del malware, Google dijo que había añadido protecciones a Google Play Protect, que ahora avisa a los usuarios cuando detecta Catwatchful o su instalador. Preguntada por Firebase, Google dijo el 25 de junio que lo estaba investigando; en el momento de la publicación los datos seguían alojados allí. La empresa que alojaba la API suspendió la cuenta del operador, lo que detuvo el servicio por poco tiempo, pero volvió en otro proveedor. Daigle informa de que el 27 de junio se puso un filtro que bloqueaba la inyección SQL. TechCrunch entregó una copia de la base de datos al servicio de avisos de filtraciones Have I Been Pwned.

## A quién afecta

La app funciona en Android. TechCrunch informa de que la mayoría de los dispositivos comprometidos estaban en México, Colombia, India, Perú, Argentina, Ecuador y Bolivia, en ese orden. El software espía se lleva las fotos, los mensajes y la ubicación en tiempo real de las víctimas, y puede escuchar a través del micrófono y usar las cámaras frontal y trasera.

## Qué se puede hacer

TechCrunch aconseja preparar un plan de seguridad antes de actuar, ya que desactivar el software espía puede alertar a quien lo instaló, y remite a la Coalition Against Stalkerware para pedir ayuda. Informa de que Catwatchful, aunque esté oculto, se puede descubrir marcando 543210 en el teclado de la app de teléfono y pulsando llamar: si está instalado, la app aparece en la pantalla. TechCrunch enlaza también su guía general para encontrar y eliminar software espía en Android. Google Play Protect ya avisa de Catwatchful y de su instalador.

## Qué se discute o no se sabe

El vendedor comercializa la app como software de control parental. La persona a la que TechCrunch identificó como responsable del servicio abrió sus correos pero no respondió, y TechCrunch no vio indicios claros de que se fuera a informar a los clientes de la filtración.

## Fuentes

- TechCrunch, [Data breach reveals Catwatchful 'stalkerware' is spying on thousands of phones](https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/), 2 de julio de 2025.
- Eric Daigle, [Taking over 60k spyware user accounts with SQL injection](https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/), 2 de julio de 2025.
