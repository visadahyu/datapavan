---
title: "El hackeo de Gravy Analytics muestra cómo los datos de ubicación de las apps llegan a los corredores de datos"
date: 2025-01-07
categories: ["data"]
params:
  source: "404 Media"
  link: "https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/"
  source2: "The Register"
  link2: "https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/"
  what: "Unos hackers afirmaron haber robado listas de clientes y datos de ubicación de teléfonos al corredor de datos Gravy Analytics, que más tarde confirmó una brecha de seguridad. Una demanda dice que las coordenadas llegaron a través de apps, entre ellas Tinder, Grindr y Candy Crush."
  why: "Los datos de ubicación de apps cotidianas pueden terminar en empresas de las que el usuario nunca ha oído hablar, y luego en manos de hackers."
  disputed: "Gravy dice que no rastrea a los usuarios por sí misma y que obtiene los datos bajo licencia de corredores y agregadores. El tamaño de 17 TB es lo que afirma el hacker, y la lista de apps procede de una demanda."
---

## Contexto

Gravy Analytics es un intermediario estadounidense de datos de ubicación; su filial Venntel ha vendido datos de ubicación de teléfonos inteligentes al gobierno de Estados Unidos, según 404 Media. En 2023 se fusionó con Unacast, una empresa fundada en Noruega. TechCrunch informa de que Gravy afirma rastrear más de mil millones de dispositivos al día y obtiene gran parte de sus datos de las pujas en tiempo real, las subastas de una fracción de segundo que deciden qué anuncio muestra un teléfono, en las que los pujadores pueden ver datos del dispositivo, su dirección IP y a veces su ubicación precisa.

## Qué pasó

El 7 de enero de 2025, 404 Media informó de que unos hackers afirmaban haber entrado en Gravy Analytics y haber robado listas de clientes, información sobre el sector en general y datos de ubicación de teléfonos inteligentes que muestran los movimientos precisos de las personas, y que amenazaban con publicarlos. The Register informa de que un delincuente publicó capturas de pantalla en XSS, un foro de ciberdelincuencia en ruso, afirmando que se habían sacado 17 TB de registros del almacenamiento en la nube de Amazon de la empresa.

En una notificación a la autoridad noruega de protección de datos, presentada por sus abogados, Gravy Analytics dijo que el 4 de enero de 2025 detectó un acceso no autorizado a su entorno en la nube de Amazon, aparentemente mediante una clave de acceso obtenida indebidamente, y que se enteró por el propio intruso. Dijo que el intruso obtuvo algunos archivos cuyo contenido, y si incluían datos personales, seguían bajo investigación; que cualquier dato personal estaba probablemente vinculado a usuarios de servicios de terceros que suministran datos a Gravy; y que cambió sus claves de acceso y desconectó brevemente su plataforma de tratamiento de datos. También informó a la Oficina del Comisionado de Información del Reino Unido.

TechCrunch informó de que el hacker publicó una muestra de más de 30 millones de puntos de ubicación, según Baptiste Robert, de Predicta Lab, que la obtuvo. Incluía dispositivos en la Casa Blanca, el Kremlin, la Ciudad del Vaticano y bases militares, y permitía seguir a una persona corriente desde Nueva York hasta su casa en Tennessee. The Register informó el 6 de febrero de 2025 de que una nueva demanda en el norte de California, al menos la cuarta contra Gravy desde enero, alega que los datos robados contenían decenas de millones de coordenadas de teléfonos en Estados Unidos, Rusia y Europa, obtenidas a través de apps como Tinder, Grindr, Candy Crush, Subway Surfers, Moovit, MyFitnessPal y muchas apps de VPN.

## A quién afecta

Personas cuyas apps del teléfono mostraron anuncios o compartieron la ubicación en el sistema publicitario, en Android y iPhone, en muchos países. TechCrunch señala que apps nombradas en la muestra, como FlightRadar, Grindr y Tinder, negaron cualquier relación comercial directa con Gravy pero reconocieron mostrar anuncios; por cómo funciona el sistema publicitario, se pueden recoger datos de los usuarios de una app sin que la app lo sepa ni lo consienta.

## Qué se puede hacer

TechCrunch, citando a la Electronic Frontier Foundation, sugiere un bloqueador de anuncios o de contenido en el teléfono. En Android, aconseja ir a Privacidad y luego Anuncios en los ajustes del teléfono y eliminar el identificador publicitario si existe la opción, o si no, restablecerlo con regularidad; en iPhone, desactivar las solicitudes de seguimiento de las apps. Añade que negar a las apps la ubicación precisa cuando no la necesitan reduce la cantidad de datos que existen.

## Qué se discute o no se sabe

Gravy dice que no rastrea a los usuarios de teléfonos ni recoge datos de ubicación directamente de las personas o las apps, sino que licencia datos disponibles comercialmente que intermediarios y agregadores compran a gran escala. El tamaño de 17 TB es una afirmación del hacker; la propia notificación de la empresa no confirmó el contenido de los archivos. La lista de apps procede de las alegaciones de una demanda, no de una conclusión de un tribunal. 404 Media constató que gran parte de los datos de ubicación se había deducido de direcciones IP en lugar de tomarse del GPS de un teléfono. Gravy-Unacast no respondió a The Register.

## Fuentes

- 404 Media, [Hackers Claim Massive Breach of Location Data Giant, Threaten to Leak Data](https://www.404media.co/hackers-claim-massive-breach-of-location-data-giant-threaten-to-leak-data/), 7 de enero de 2025 (solo el comienzo se puede leer gratis).
- The Register, [Coordinates of millions of smartphones feared stolen, sparking yet another lawsuit against data broker](https://www.theregister.com/2025/02/06/gravy_analytics_data_breach_suit/), 6 de febrero de 2025.
- Gravy Analytics / Unacast, [Notification of a personal data breach to the Norwegian Data Protection Authority](https://s3.documentcloud.org/documents/25485205/datatilsynet-unacast-security-incident-notification-redacted.pdf) (copia con partes tachadas en DocumentCloud), enero de 2025.
- TechCrunch, [A breach of Gravy Analytics' huge trove of location data threatens the privacy of millions](https://techcrunch.com/2025/01/13/gravy-analytics-data-broker-breach-trove-of-location-data-threatens-privacy-millions/), 13 de enero de 2025.
