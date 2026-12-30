---
title: "Falsas apps Meta Muse y Ads Manager para iPhone buscaban cuentas de Facebook"
date: 2026-12-17
categories: ["malware", "data"]
params:
  head: "Falsas apps Meta Muse y Ads Manager en la App Store"
  source: "Hussein Saleh"
  link: "https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/"
  source2: "Fox News"
  link2: "https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts"
  what: "Unas apps de la App Store de Apple que se hacían pasar por Muse, el asistente de Meta, o por Ads Manager estaban hechas para apoderarse de cuentas de Facebook, según informó el investigador independiente Hussein Saleh el 1 y el 17 de diciembre. Comprobó que pasaban la revisión de Apple como herramientas inofensivas y que después un servidor activaba en ellas un inicio de sesión de Facebook. La página de inicio de sesión era la auténtica de Facebook, abierta en la ventana de navegador de la propia app, donde esta puede leer la sesión iniciada. Varias compraron anuncios que las colocaban por encima de las apps de la propia Meta en la búsqueda de la tienda. Apple confirmó que retiró las 19 apps de noviembre y que nueve de ellas podían cambiar su funcionamiento después de la aprobación."
  why: "La autenticación en dos pasos no ayuda en este caso: la persona inicia sesión en el Facebook auténtico y la sesión se roba después. Por la misma razón, dice Saleh, puede que no baste con cambiar la contraseña; también hay que cerrar las demás sesiones. Una app que Apple retira de la tienda puede seguir en un teléfono. El caso muestra además que un puesto en la tienda oficial, incluso el primero de la búsqueda, no demuestra que una app sea de la empresa cuyo nombre lleva."
  disputed: "Saleh examinó tres de las 19 apps de noviembre; cuenta las demás porque encajan en el patrón. En una app de Muse, el inicio de sesión ya se había enviado, pero seguía desactivado cuando lo capturó, y no pudo abrir el campo cifrado que, según cree, contiene el destino de la sesión. Que esa app envíe la sesión fuera es una deducción suya a partir de las apps anteriores. No se encontró respuesta de Apple sobre las apps de Muse, y no se sabe cuántas cuentas fueron robadas."
---

## Contexto

Apple revisa las apps antes de que lleguen a la App Store. Saleh dice que comunicó este método a Apple por primera vez el 19 de julio de 2025. Las apps de entonces se abrían como un bloc de notas, un mapa o un monedero y más tarde mostraban un inicio de sesión de Facebook. En una de ellas inició sesión con una cuenta de prueba de Meta. En un plazo de entre dos y cuatro horas, la cuenta había perdido su cuenta publicitaria y su portafolio comercial, y aparecieron en ella publicaciones que él no había escrito. Según su relato, Apple retiró las apps, pero cerró su informe por considerarlo fuera del ámbito de su equipo de seguridad de productos.

Meta lanzó Muse, su agente personal de IA, el 8 de septiembre de 2026. Eso dio a este tipo de apps un nombre nuevo que copiar.

## Qué pasó

**En noviembre,** entre los días 18 y 30, se aprobaron 19 apps que se parecían a Meta Ads Manager o a Meta Business Suite, cada una con una cuenta de desarrollador distinta. El 30 de noviembre y el 1 de diciembre, dos de ellas ocuparon por turnos el puesto de pago por encima de las apps de Meta al buscar «ads manager». En una prueba, una app funcionaba como herramienta para negocios en modo avión y se convirtió en «Meta Ads Manager» segundos después de conectarse, sin ninguna actualización. En las tres apps que examinó, Saleh encontró los nombres de las cookies de sesión de Facebook, los pequeños archivos que mantienen a una persona con la sesión iniciada, y funciones para leer cookies y subir datos. Publicó su informe el 1 de diciembre, y para el 2 de diciembre las 19 habían desaparecido.

**En diciembre,** nuevas apps copiaron el logotipo de Muse o el de Business Suite. La captura que hizo Saleh de una de ellas, Muse Agent - Advertisers, muestra cómo un servidor le entregaba en cada arranque una pantalla completa de inicio de sesión de Facebook, con un interruptor en posición de apagado. Grabó en vídeo cómo otra, Agen AI – Profit Tracker, se convertía sin actualizarse en «Meta Agen AI», con un inicio de sesión de Facebook. Las páginas del propio servidor, escribe, describen un servicio en el que otras personas pueden registrarse y que pueden usar con sus propias apps. Su lista de seguimiento da por retiradas antes de acabar el 19 de diciembre las apps que él vincula a ese servidor.

## A quién afecta

A quienes instalaron una de estas apps en un iPhone o un iPad e iniciaron sesión en Facebook dentro de ella. Con la sesión, dice Saleh, un atacante llega a todo lo que controla la cuenta: páginas, cuentas publicitarias con sus presupuestos y cuentas vinculadas de Instagram y WhatsApp.

Consultada el 25 de diciembre de 2026, su lista cuenta 39 apps falsas de Meta desde julio de 2025, 38 de ellas retiradas. Unas pocas solo usaban el nombre de Muse y cobraban dinero; en ellas no encontró ningún inicio de sesión de Facebook.

## Qué se puede hacer

- Antes de iniciar sesión, comprobar en la tienda el nombre del desarrollador. Las apps de la propia Meta las publica Meta Platforms, Inc.
- No fiarse del primer resultado de la búsqueda si está marcado como anuncio.
- Comparar las apps del teléfono con los nombres de la lista de Saleh o de la de Fox News. En un iPhone están en Ajustes, «General», «Almacenamiento del iPhone».
- Quien haya iniciado sesión a través de una app así debería eliminarla, cambiar la contraseña de Facebook desde un dispositivo de confianza y cerrar todas las demás sesiones, en el Centro de cuentas o en la configuración de la cuenta de Meta, en «Contraseña y seguridad», «Dónde has iniciado sesión». Saleh advierte de que la sesión robada puede parecer allí un inicio de sesión propio.
- Quien administre una cuenta de empresa debería además buscar administradores y socios desconocidos y revisar los métodos de pago y los gastos recientes.
- Mantener activada la autenticación en dos pasos, aconseja Fox News: sigue protegiendo frente a muchos otros ataques.

## Qué se discute o no se sabe

Apple dijo a Fox News que nueve de las 19 tenían funciones que las cambiaban después de la aprobación; no lo dijo de las 19. También dijo que los desarrolladores habían sido expulsados de su programa o estaban en proceso de serlo. Un portavoz de Meta calificó a quienes están detrás de las apps de «highly adversarial» (algo así como «muy combativos») y aconsejó descargar Ads Manager solo desde la ficha oficial de Meta.

Según The Hacker News, cinco apps de Muse se apoderaban de cuentas de Facebook. La lista de Saleh dice que una de las cinco, Muse Ai Prompt Helper: Agent, cobraba por su uso y no robaba sesiones.

No se sabe quién está detrás de las apps. Saleh subraya que los nombres de los vendedores en la tienda pueden ser identidades compradas, inventadas o robadas, así que aquí no se da ninguno.

## Fuentes

- Hussein Saleh, [Fake Meta Muse AI Apps Are Stealing Facebook Accounts on the App Store](https://husseinsaleh.com/2026/12/17/fake-meta-muse-ai-apps-steal-facebook-accounts/), 17 de diciembre de 2026.
- Fox News, [Apple removes 19 fake apps targeting Facebook accounts](https://www.foxnews.com/tech/apple-removes-19-fake-apps-targeting-facebook-accounts), 14 de diciembre de 2026.
- Hussein Saleh, [19 Fake Meta Ads Manager Apps Passed App Store Review in 12 Days. Apple Sold Two of Them Its Top Ad Slot](https://husseinsaleh.com/2026/12/01/fake-meta-ads-manager-apps-pass-app-store-review-apple-ads/), 1 de diciembre de 2026, actualizado el 2 de diciembre de 2026.
- Hussein Saleh, [The Fake Meta Apps Apple Keeps Approving](https://husseinsaleh.com/fake-meta-apps-tracker/), consultado el 25 de diciembre de 2026.
- The Hacker News, [Five Fake Meta Muse Apps on Apple's App Store Hijack Facebook Accounts Despite 2FA](https://thehackernews.com/2026/12/five-fake-meta-muse-apps-on-apples-app.html), 19 de diciembre de 2026.
