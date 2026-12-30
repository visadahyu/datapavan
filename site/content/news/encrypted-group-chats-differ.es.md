---
title: "Signal, WhatsApp: no todo el grupo ve siempre el mismo chat"
date: 2026-12-27
categories: ["flaws"]
params:
  source: "Charla en el 40C3 (media.ccc.de)"
  link: "https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co"
  source2: "Gegenhuber et al. (USENIX Security 2026)"
  link2: "https://arxiv.org/abs/2607.27510"
  what: "En los chats de grupo de Signal, WhatsApp, iMessage y Threema, un miembro que usa una app modificada puede mostrar a otros miembros mensajes o resultados de encuestas distintos, y las apps no lo advierten con claridad. Unos investigadores de Austria lo describieron en un artículo en julio y volvieron a mostrarlo en el congreso 40C3 de Hamburgo el 27 de diciembre. El cifrado no está roto, y nadie ajeno al grupo puede leer los mensajes por esta vía. Los cuatro fabricantes han acusado recibo de los hallazgos. Según la charla, WhatsApp y Threema han corregido algunos puntos en sus propias apps, pero nadie ha cambiado el diseño que está detrás del problema."
  why: "El cifrado de extremo a extremo protege lo que dice un mensaje frente a personas ajenas. No promete que todos en un grupo reciban el mismo mensaje. En estos grupos se acuerdan citas, votaciones y decisiones, y cada cual toma lo que ve por lo que ven todos los demás. El peligro no es solo un miembro deshonesto: quien se haya apoderado del dispositivo de un miembro puede hacer lo mismo."
  disputed: "Fabricantes e investigadores no coinciden en si esto es un fallo que haya que corregir. Según la charla, Apple dice que funciona como está previsto, y Signal dice que por ahora no lo corregirá, aunque puede haber cambios cuando rehaga sus grupos. Ninguna de las fuentes informa de un grupo engañado de esta manera fuera de las pruebas y demostraciones de los propios investigadores."
---

## Contexto

Signal, WhatsApp, iMessage y Threema cifran de extremo a extremo los chats de grupo. Los expertos saben desde 2009 que ese cifrado no garantiza por sí solo que todos los miembros vean la misma conversación, dicen los investigadores. Desde entonces los grupos han crecido y se han añadido encuestas: iMessage y Signal, los últimos de los cuatro, las tienen desde 2025.

## Qué pasó

**El artículo.** Los investigadores, de la IT:U, la Universidad de Viena y SBA Research, comunicaron sus hallazgos a los cuatro fabricantes el 6 de febrero de 2026 y los publicaron en julio. En grupos formados por sus propias cuentas, un miembro con una app modificada envió a unos un mensaje y a otros otro distinto, o dejó fuera a alguien. Los demás usaban las apps oficiales, que no mostraron ninguna advertencia clara.

**Las encuestas.** Quien inicia una encuesta puede plantear una pregunta distinta a algunos miembros o, en algunas de las apps, cambiar el orden de las respuestas. Los votos cuentan entonces para algo que el votante no quería decir. En Threema, el creador también puede enviar un resultado falso al cerrar la encuesta.

**La charla.** En el 40C3, más de 200 personas del público se unieron a un grupo de prueba en Signal. Distintos participantes vieron contenidos distintos en el mismo mensaje, informa heise online.

**Las respuestas de los fabricantes en julio,** tal como las recoge el artículo: Meta, propietaria de WhatsApp, pagó una recompensa de 1000 dólares estadounidenses y pensaba corregir puntos de su propia app. Threema pensaba hacer lo mismo, pero sin cambiar el diseño en un futuro próximo. Apple no preveía cambios por el momento. Signal dijo que una vista coherente no es hoy un objetivo explícito de su seguridad, pero que el rediseño de sus chats de grupo puede acercarla.

**En diciembre,** dice la charla, WhatsApp y Threema habían corregido algunos puntos en sus propias apps y no van a cambiar el diseño. Apple considera que el comportamiento es intencionado. La respuesta de Signal es «won't fix, yet», es decir, por ahora no se corregirá; los investigadores siguen en contacto con ella.

**Trabajos anteriores.** El mismo equipo había mostrado que cualquiera que conozca un número de teléfono puede enviar señales silenciosas a un usuario de Signal o WhatsApp. Eso revela cuándo está en línea un teléfono y cuántos dispositivos usa la persona. Todavía funciona, según la charla y heise online. El equipo también había contado 3500 millones de cuentas de WhatsApp probando números de teléfono; desde entonces WhatsApp ha limitado esas consultas.

## A quién afecta

A quienes participan en chats de grupo en cualquiera de las cuatro apps de mensajería. El atacante tiene que ser miembro del grupo o controlar el dispositivo de un miembro. Los investigadores dicen que esto importa sobre todo en los grupos grandes, a los que a menudo se entra con un enlace y donde no se puede confiar en todos los miembros.

## Qué se puede hacer

No mucho: las fuentes no mencionan ningún ajuste que lo impida. Lo que queda es la cautela.

- En una votación o una decisión importante, preguntar a los demás por otra vía, en persona o en una llamada, qué ven: la pregunta, las respuestas y el resultado.
- No tomar una encuesta en un chat de grupo como prueba de lo que decidió el grupo.
- La aprobación de otros bajo un enlace dice poco. En el ejemplo del artículo estaban reaccionando a otro enlace, inofensivo.

Los investigadores no desaconsejan las apps de mensajería cifrada. La descripción de la charla dice que el cifrado es algo bueno, solo que no es el final de la historia.

## Qué se discute o no se sabe

heise online cuenta las respuestas de los fabricantes de forma algo distinta: en su artículo, WhatsApp y Signal corrigieron errores concretos, mientras que Apple y Threema solo tomaron nota de los hallazgos. El relato de arriba sigue las palabras de los propios investigadores.

El artículo propone cambios con los que Signal y WhatsApp podrían al menos advertir a sus usuarios. Según la charla, no se ha adoptado ninguno. Las fuentes no dicen si alguien ha usado el método contra un grupo real. Los investigadores dicen que los archivos de registro pueden contener rastros, pero que pocas personas los revisan.

## Fuentes

- Aljosha Judmayer y Gabriel Gegenhuber, [End-to-End Encryption is not the End of the Story: Security and Privacy Issues in Signal, WhatsApp & Co.](https://media.ccc.de/v/40c3-2718-end-to-end-encryption-is-not-the-end-of-the-story-security-and-privacy-issues-in-signal-whatsapp-co), charla en el 40C3, 27 de diciembre de 2026.
- Gabriel K. Gegenhuber y otros, [Send and Pretend: Exploiting Transcript Consistency Issues in End-to-End Encrypted Group Chats](https://arxiv.org/abs/2607.27510), 29 de julio de 2026, con [el texto completo](https://arxiv.org/html/2607.27510).
- USENIX Security 2026, [la página del artículo](https://www.usenix.org/conference/usenixsecurity26/presentation/gegenhuber), agosto de 2026.
- heise online, [40C3: Why encrypted group chats offer a false sense of security](https://www.heise.de/en/news/40C3-Why-encrypted-group-chats-offer-a-false-sense-of-security-11572190.html), 28 de diciembre de 2026.
