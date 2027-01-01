---
title: "Apple y Google dirán a las apps el rango de edad de cada persona, en algunos lugares sin posibilidad de negarse"
date: 2026-12-23
categories: ["law", "data"]
params:
  head: "Apple y Google dan tu rango de edad a apps, a veces por ley"
  source: "Apple"
  link: "https://developer.apple.com/support/age-assurance/"
  source2: "Android Developers (Google)"
  link2: "https://developer.android.com/distribute/age-appropriate-experiences/regional-protections"
  what: "Desde enero de 2027, el rango de edad de más usuarios de teléfonos se pasará a cualquier app que lo pida, sin que puedan negarse. Apple dice que, en las Cuentas de Apple creadas en California desde el 1 de enero, lo comparte automáticamente. Google dice que Google Play lo hace de forma obligatoria con los usuarios de California y Brasil desde enero. En Texas, según sus páginas, las dos empresas ya lo comparten. En la mayoría de los demás lugares decide la persona, o el padre o la madre del menor. Según las páginas de ambas empresas, la app recibe un rango, como de 13 a 15 o 18 o más, y no la fecha de nacimiento."
  why: "La norma está pensada para los niños, pero alcanza también a los adultos: la app se entera de que alguien tiene 18 años o más. También puede saber cómo se estableció la edad, por ejemplo por declaración de la propia persona o mediante una comprobación. Donde compartir es obligatorio, el ajuste de Google queda en «Compartir siempre» y no se puede cambiar. El de Apple también está allí en «Siempre», con límites para cambiarlo. En los demás lugares, el ajuste empieza por preguntar, y la persona puede elegir no compartir nunca."
  disputed: "Las páginas de Apple no concuerdan entre sí. Sobre California, la de desarrolladores habla de las cuentas creadas desde el 1 de enero y la de usuarios, de las creadas desde el 29 de diciembre. Sobre Brasil, una dice que la persona o su padre o madre acepta compartir, y la otra, que no se puede desactivar. La Electronic Frontier Foundation (EFF) dice que la ley de California conduce a la censura y pone en riesgo más datos personales. Google dice que le preocupan la privacidad y la confianza en algunas partes de las leyes estatales de EE. UU."
---

## Contexto

Varias leyes quieren ahora que las apps sepan si un usuario es menor. Apple y Google responden con una herramienta cada una, Declared Age Range y Play Age Signals. La app pregunta a la herramienta, y el sistema del teléfono o la tienda de apps responde con un rango.

Un análisis de una comisión de la Asamblea de California, de abril de 2026, describe la ley de ese estado tal como era entonces. Al configurar la cuenta, un adulto indica la edad o la fecha de nacimiento del menor que usa el dispositivo. Las apps deben pedir el rango cuando se descargan y se abren. Solo pueden pasarlo a otros en la medida en que lo exija la ley.

## Qué pasó

El 23 de diciembre, Apple actualizó su página para desarrolladores. En California, un padre, madre o tutor debe confirmar la edad de toda persona menor de 18 años que abra una Cuenta de Apple nueva desde el 1 de enero de 2027. En Alabama, Apple ha pausado sus planes porque el estado no ha terminado sus normas; Google espera empezar allí a mediados de 2027.

**Lo que una app sabe por Google Play:**

- Uno de cuatro rangos: de 0 a 12, de 13 a 15, de 16 a 17, o 18 o más. En su lugar, una app puede fijar hasta tres límites de edad propios.
- Un código sobre el origen de la edad: declarada por la persona, gestionada por su padre o madre, o comprobada, por ejemplo con una tarjeta de crédito, un selfi o un documento de identidad. Los códigos de comprobación solo se dan donde comprobar es obligatorio.

Las condiciones de Google permiten a las apps usar la respuesta solo para ofrecer contenido adecuado a la edad, no para publicidad ni para crear perfiles.

**Lo que una app sabe por Apple:** el rango y una señal de cómo se estableció. Si se trata de un menor de edad, también puede saber si ciertos controles parentales están activados.

**Si se avisa a la persona.** Donde compartir es obligatorio en estados de EE. UU., Google no muestra ninguna pregunta en la app. Apple dice que a los usuarios de Texas se les notifica cuando se comparte su rango; lo que escribe sobre California no menciona ningún aviso.

## A quién afecta

- **Texas:** según la página de Apple para desarrolladores, a las cuentas creadas desde el 4 de junio de 2026; en Google Play, a los usuarios que Google considera incluidos.
- **California:** a las cuentas creadas desde el 1 de enero de 2027, según la página de Apple para desarrolladores, o desde el 29 de diciembre de 2026, según su página para usuarios (con la versión 27.3 o posterior); a los usuarios de Google Play desde enero.
- **Brasil:** a los usuarios de Google Play desde enero. Sobre Apple, véase más arriba.
- **En todos los demás lugares:** una app puede preguntar, y la persona o su padre o madre puede decir que no. Apple dice que pronto habrá nuevas normas de edad para sus cuentas en Indonesia y los Emiratos Árabes Unidos, y señala Utah y Luisiana con un «próximamente».

## Qué se puede hacer

- **Android:** en Google Play Store, tocar la foto de perfil y después Ajustes, Compartir edad y familia, Compartir el intervalo de edad. Las opciones son «Compartir siempre», «Preguntar antes de compartir», que es la predeterminada, y «No compartir nunca». La misma página enumera las apps que lo han pedido.
- **iPhone:** en Ajustes, tocar el propio nombre y después Información personal, Rango de edad para las apps. Muestra qué apps han pedido el rango y cuáles lo han recibido. Para un menor de un grupo de En familia, su padre o madre lo configura en Ajustes, Familia.
- **California, Apple:** un adulto con una cuenta nueva que no quiera demostrar su edad puede seguir usando el dispositivo, pero no descargar apps con clasificación 18+, dice Apple.

## Qué se discute o no se sabe

PPC Land, una publicación especializada en publicidad, señala que la página de Apple del 23 de diciembre no dice cómo tratará las cuentas de California que ya existían. La página de Apple para usuarios, del 29 de diciembre, no lo aclara: solo nombra las cuentas nuevas, pero empieza la frase sobre compartir el rango con «Para todas las cuentas». Ninguna de las fuentes dice cuántas apps piden el rango.

La EFF, una organización de derechos digitales, sostiene que las apps pueden dejar fuera a los jóvenes para evitar responsabilidades, y que los datos de edad estarán en manos de más empresas. El análisis de la Asamblea dice que la ley impide que las apps hagan como si no las usaran niños.

## Fuentes

- Apple, [Age assurance frameworks and updates](https://developer.apple.com/support/age-assurance/), 23 de diciembre de 2026.
- Google, [Regional age-related protections on Play](https://developer.android.com/distribute/age-appropriate-experiences/regional-protections), 15 de diciembre de 2026.
- Google, [Understand age signals responses](https://developer.android.com/google/play/age-signals/understand-age-signals-responses), [Request age signals](https://developer.android.com/google/play/age-signals/request-age-signals) y [Play Age Signals overview](https://developer.android.com/google/play/age-signals/overview), leído el 1 de enero de 2027.
- Google, [About age range sharing on Google Play](https://support.google.com/googleplay/answer/17232873), leído el 1 de enero de 2027.
- Google, [Changes to Google Play for upcoming app store bills for users in applicable US states](https://support.google.com/googleplay/android-developer/answer/16569691), leído el 1 de enero de 2027.
- Apple, requisitos de edad para una Cuenta de Apple en [California](https://support.apple.com/en-us/149442), 29 de diciembre de 2026, y en [Brasil](https://support.apple.com/en-us/126783), 26 de octubre de 2026.
- Apple, [Share your age range with apps](https://support.apple.com/en-us/122770), 14 de septiembre de 2026, y [Age Range for Apps & Privacy](https://www.apple.com/legal/privacy/data/en/age-range-for-apps/), leído el 1 de enero de 2027.
- California State Assembly, Committee on Privacy and Consumer Protection, [análisis de la AB 1856](https://apcp.assembly.ca.gov/system/files/2026-04/ab-1856-wicks-apcp-analysis.pdf), 21 de abril de 2026.
- PPC Land, [California gets Apple's age checks on January 1. Alabama gets a pause](https://ppc.land/california-gets-apples-age-checks-on-january-1-alabama-gets-a-pause/), 27 de diciembre de 2026.
- Electronic Frontier Foundation, [A.B. 1043's Internet Age Gates Hurt Everyone](https://www.eff.org/deeplinks/2026/03/ab-1043s-internet-age-gates-hurt-everyone), 12 de marzo de 2026.
