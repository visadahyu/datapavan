---
title: "Google retira apps con un SDK que recopila datos, presente según estimaciones en 60 millones de dispositivos"
date: 2022-04-06
categories: ["data"]
params:
  head: "Measurement Systems: Google retira apps con este SDK"
  source: "SiliconANGLE (on the AppCensus findings)"
  link: "https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/"
  source2: "Bitdefender"
  link2: "https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies"
  what: "Investigadores de AppCensus encontraron en apps de Google Play un SDK de la empresa panameña Measurement Systems que obtenía números de teléfono, direcciones de correo electrónico y datos de GPS y podía leer el portapapeles. Se estimó que las apps que lo llevaban estaban en al menos 60 millones de dispositivos. Google retiró decenas en marzo de 2022."
  why: "Apps comunes, entre ellas apps de oración y de radares de velocidad, llevaban este código, y su fabricante pagaba a los desarrolladores por incluirlo."
  disputed: "Varias informaciones vincularon a la empresa con un contratista de defensa estadounidense mediante registros corporativos y de sitios web. Measurement Systems lo calificó de falso y negó cualquier vínculo de ese tipo."
---

## Contexto

Muchas apps incluyen kits de desarrollo de software (SDK), código de otras empresas que añade funciones o genera ingresos. Algunos fabricantes de SDK pagan a los desarrolladores de apps por incluir su código y luego recogen datos de los usuarios de las apps. Los usuarios no suelen poder ver qué SDK lleva una app.

## Qué pasó

Serge Egelman, del International Computer Science Institute y de la Universidad de California en Berkeley, y Joel Reardon, de la Universidad de Calgary, que dirigen la empresa de análisis de apps AppCensus, encontraron en apps de Android de Google Play un SDK que recogía datos de los usuarios para Measurement Systems S. de R.L., una empresa con sede en Panamá. Avisaron a Google, a los reguladores de privacidad de Estados Unidos y a The Wall Street Journal, que publicó los hallazgos el 6 de abril de 2022.

Según el resumen de los informes de SiliconANGLE, el SDK recogía números de teléfono, direcciones de correo electrónico, la ubicación GPS e identificadores del teléfono. También podía recoger lo que había en el portapapeles, como contraseñas, al usar copiar y pegar, y examinar partes del almacenamiento del teléfono, incluidos los archivos de la carpeta de descargas de WhatsApp. Bitdefender, citando a AppCensus, añade los códigos IMEI y los nombres de las redes Wi-Fi, y señala que distintas apps llevaban distintas implementaciones del SDK, así que los datos variaban de una app a otra. El Journal informó de que Measurement Systems pagaba a desarrolladores de todo el mundo por incluir el SDK, y les decía que quería sobre todo datos de Oriente Medio, Europa Central y del Este y Asia.

Reardon escribió que una base de datos que vincule las direcciones de correo y los números de teléfono reales de las personas con su historial de ubicación preciso podría usarse para consultar los movimientos de una persona a partir de su número de teléfono o su correo, y para atacar a periodistas, disidentes o rivales políticos.

Tras el informe de los investigadores, Google retiró de Google Play las apps que llevaban el SDK el 25 de marzo de 2022. Un portavoz de Google dijo que podrían volver si se eliminaba el SDK.

## A quién afecta

Los usuarios de las apps de Android que llevaban el SDK. Entre ellas había varias apps de oración musulmanas descargadas más de 10 millones de veces, una app que detecta radares de velocidad en las autopistas y otras apps populares; Bitdefender escribe que los investigadores identificaron 11 apps, mientras que SiliconANGLE informa de que Google retiró decenas. Se calculó que las apps con el SDK estaban instaladas en al menos 60 millones de dispositivos Android.

## Qué se puede hacer

Las fuentes no dan pasos concretos. Bitdefender señala que la retirada de las apps de la tienda de Google no detiene la recogida en los teléfonos donde siguen instaladas.

## Qué se discute o no se sabe

Los informes vincularon a Measurement Systems, mediante registros mercantiles y registros web, con un contratista de defensa de Virginia que hace trabajos de inteligencia cibernética, defensa de redes e interceptación de inteligencia para agencias de seguridad nacional de Estados Unidos. AppCensus comprobó que el dominio de la empresa lo había registrado VOSTROM Holdings, una empresa de Virginia que también registró Packet Forensics, según cita Bitdefender. Measurement Systems dijo que las acusaciones eran falsas y que no tiene vínculos con contratistas de defensa estadounidenses. El Departamento de Defensa de EE. UU. dijo, en respuesta al informe, que compra datos públicos y disponibles comercialmente para apoyar su análisis de amenazas extranjeras. Las fuentes no establecen quién recibió los datos recogidos.

## Fuentes

- SiliconANGLE, [Google removes Android apps with spyware linked to US security agencies](https://siliconangle.com/2022/04/06/google-removes-android-apps-spyware-linked-us-security-agencies/), 6 de abril de 2022.
- Bitdefender, [Google Removes Spying Apps from Store; Data Possibly Collected by US Agencies](https://www.bitdefender.com/blog/hotforsecurity/google-removes-spying-apps-from-store-data-possibly-collected-by-us-agencies), 8 de abril de 2022.
