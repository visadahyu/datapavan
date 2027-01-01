---
title: "Claude envió títulos de chats y la ubicación de algunos teléfonos a una empresa de detección de fraude, dice Anthropic"
date: 2027-01-01
categories: ["data"]
params:
  head: "Claude: títulos de chats y ubicación de algún móvil, a Sift"
  source: "Anthropic"
  link: "https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html"
  what: "Anthropic, la empresa que hace el asistente de IA Claude, dice que envió sin querer los títulos de chats, proyectos y artefactos a Sift, una empresa que utiliza para detectar cuentas falsas y fraude. En casos que califica de limitados, Sift también puede haber recogido la ubicación de un teléfono, cuando la persona había dado acceso a ella a la app móvil de Claude. Los títulos salieron de las versiones web y de escritorio, en distintos momentos entre junio de 2024 y diciembre de 2026. Anthropic dice que no se compartieron conversaciones completas y que Sift colabora con ella para borrar los datos. Días antes había puesto fin a una comprobación oculta del dispositivo en su app de escritorio, y había dicho que sus apps para teléfono contenían código para otra parecida."
  why: "El título de un chat suele ser un resumen breve de este y puede repetir palabra por palabra lo que escribió la persona. En los teléfonos lo que importa es la ubicación: el acceso que se da a una app también puede servir a otra empresa cuyo código va dentro de ella. Anthropic dice que se trata de versiones de la app publicadas entre septiembre de 2025 y julio de 2026, y pide a quienes usan iOS y Android que tengan la versión 1.260709 o posterior."
  disputed: "Que fuera sin querer, que no se enviaran conversaciones completas y que los datos se estén borrando es solo la palabra de Anthropic. No dice a cuántas personas afecta ni lo precisa que era la ubicación. Sobre la comprobación del dispositivo, los críticos acusan a la empresa de restar importancia a lo que su código podía hacer. El investigador de seguridad Patrick Wardle, que examinó la versión para Mac, no llamaría software espía «en el sentido tradicional» a la comprobación, por lo que pudo verificar en macOS, y considera verosímil la explicación de Anthropic."
---

## Contexto

Anthropic dice que ha visto un aumento de cuentas falsas que se abren en masa y se revenden, también a personas a las que ha vetado. Para detectarlas utiliza Sift, una empresa externa. Los artefactos son documentos y pequeñas aplicaciones que Claude crea en un chat.

## Qué pasó

El 27 de diciembre, un desarrollador que usa el nombre WildVariable01 escribió sobre un módulo oculto en Claude Desktop que examinaba el ordenador. Anthropic confirmó la comprobación y le puso fin. Otros siguieron buscando y encontraron el código de Sift en las versiones de escritorio y web. Más tarde, Anthropic publicó una página sobre lo que había enviado a Sift.

**En los teléfonos:**

- Ubicación. Si una persona había dado acceso a ella a la app de Claude, Sift puede haber recogido la ubicación del dispositivo.
- Comprobación del dispositivo. Anthropic dice que sus apps para iOS y Android contenían código «relacionado con una prueba similar». Está desactivado, los datos recogidos se están borrando y próximas actualizaciones eliminarán el código.

**En la web y en el ordenador:**

- Títulos de chats, proyectos y artefactos.
- Direcciones de páginas. Si alguien abrió Claude desde un enlace con una pregunta ya escrita, la dirección puede haber incluido esa pregunta.
- Comprobación del dispositivo. Se hizo en la app de escritorio del 15 al 27 de diciembre, en menos del 10 % de las cuentas Free, Pro, Max y Ultra, dice Anthropic. Recogió detalles del hardware, el sistema y la red, si se usaba una VPN o un proxy, e identificadores del dispositivo. Según Anthropic, estos se convertían en un código irreconocible (un hash) en el propio ordenador antes de enviarse, salvo una clave creada por la propia app, que se convertía antes de guardarse. Anthropic dice que la prueba no leyó chats ni documentos.

El investigador Lukasz Olejnik dice que el código de Sift en la app de escritorio y en el sitio web envía el identificador de la cuenta y casi 80 datos del dispositivo. Según él, se carga desde una dirección de Anthropic, por lo que los bloqueadores pueden no advertir que los datos van a otra empresa.

The Hacker News informa además de una segunda comprobación, pensada para recoger 23 datos del navegador y del dispositivo. Desde entonces se ha eliminado de Claude Desktop.

## A quién afecta

Por la ubicación: a quienes dieron acceso a ella a la app de Claude en iOS o Android, en versiones publicadas entre septiembre de 2025 y julio de 2026. Por los títulos: a los usuarios de Claude en la web y en la app de escritorio, en todos los planes (de junio de 2024 a diciembre de 2026); de Claude Code en la web (de enero a mayo de 2026) y en la app de escritorio (de enero a diciembre de 2026); y de Claude Duet en la web y en la app de escritorio (de septiembre a diciembre de 2026). La lista de Anthropic no menciona aquí ninguna app para teléfono. Excluye, entre otros, la API y Claude Code en la terminal.

## Qué se puede hacer

- En el teléfono, actualizar Claude a la versión 1.260709 o posterior, e instalar la próxima actualización, que elimina el código de la comprobación del dispositivo.
- Mirar en los ajustes del teléfono si Claude tiene acceso a la ubicación y retirárselo si no hace falta. Anthropic dice que el acceso de la app móvil se gestiona ahí.
- En la web, recargar las pestañas abiertas. En el ordenador, actualizar y reiniciar Claude Desktop.

Sobre la comprobación del dispositivo, Anthropic dice que nadie tiene que hacer nada para que se borren los datos, y que solo conserva lo que exige la ley.

## Qué se discute o no se sabe

Anthropic no dice qué recogió la comprobación en las apps para teléfono, cuándo ni de cuántas personas. Los análisis externos leídos para esta noticia son de las versiones de escritorio y web. Anthropic dice que sigue investigando qué llegó a Sift y que está revisando lo que comparte con otras empresas. También dice que Sift le ha asegurado que los títulos no se usan para entrenar los modelos de Sift. Ninguna de las fuentes recoge una declaración de Sift.

La propia Anthropic dice que el código de la comprobación del dispositivo era «más amplio de lo que la prueba requería» y podría haber accedido a datos que no recogió. En una prueba sin conexión de la versión para Windows, WildVariable01 contó 153 consultas al sistema. CyberInsider escribe que también abarcaban nombres de usuario locales y el recuento de la actividad del teclado y el ratón.

El criptógrafo Nadim Kobeissi acusa a Anthropic de minimizar su responsabilidad, y el investigador de IA Delip Rao dice que se ha convertido en «una empresa de vigilancia masiva». Anthropic dice que su objetivo era frenar las cuentas falsas creadas en masa y que buscará formas de ser más transparente sobre este tipo de pruebas.

Datapavan se desarrolla con la ayuda de Claude, y el borrador de esta noticia también se escribió con su ayuda.

## Fuentes

- Anthropic, [Chat titles and location data erroneously shared with our fraud prevention provider](https://support.claude.com/en/articles/19350237-chat-titles-and-location-data-erroneously-shared-with-our-fraud-prevention-provider), último cambio el 1 de enero de 2027.
- The Hacker News, [Anthropic Removes Hidden Claude Desktop Fingerprinting Module, Disables Similar Android and iOS Code](https://thehackernews.com/2026/12/anthropic-removes-hidden-claude-desktop.html), 29 de diciembre de 2026, actualizado después.
- Anthropic, [Removing a fraud prevention test from Claude](https://support.claude.com/en/articles/19289096-removing-a-fraud-prevention-test-from-claude), último cambio el 29 de diciembre de 2026.
- CyberInsider, [Anthropic rolls back Claude fingerprinting, pledges to delete user data](https://cyberinsider.com/anthropic-removes-claude-desktop-device-fingerprinting/), 29 de diciembre de 2026.
- Anthropic, [Does Claude use my location?](https://privacy.claude.com/en/articles/11186740-does-claude-use-my-location), leído el 1 de enero de 2027.
