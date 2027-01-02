---
title: "Una app de VPN falsa para Android puede tomar el control total de los teléfonos sin la corrección de noviembre, dice Kaspersky"
date: 2026-12-30
categories: ["malware", "vpns", "flaws"]
params:
  head: "Una VPN falsa puede tomar el control de Android: Kaspersky"
  source: "Kaspersky"
  link: "https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android"
  source2: "Android Security Bulletin"
  link2: "https://source.android.com/docs/security/bulletin/2026/2026-11-01"
  what: "Kaspersky informó el 30 de diciembre de que personas que buscaban una app de VPN descargaron una falsa desde páginas de phishing, como archivo APK. Según la empresa, la app permite a los atacantes llevarse las claves privadas de monederos de criptomonedas, ver la pantalla, usar la cámara y el micrófono, leer los SMS y obtener la lista de apps instaladas. En los dispositivos donde sigue abierto un fallo que Google corrigió en noviembre, los atacantes podrían obtener acceso root, el nivel más alto de control. Kaspersky no dice el nombre de la app ni cuántos dispositivos resultaron afectados."
  why: "Con acceso root, los atacantes pueden dar órdenes al dispositivo sin que su dueño toque ni apruebe nada. El fallo, CVE-2026-43284, está corregido en los dispositivos Android con el nivel de parche de seguridad del 5 de noviembre de 2026 o posterior. Eso no vuelve inofensiva la app en un teléfono actualizado: Kaspersky dice que los atacantes también pueden poner una página de inicio de sesión falsa encima de cualquier app que abra el dueño, para conseguir una contraseña."
  disputed: "El informe procede solo de Kaspersky, que vende protección contra apps de este tipo. No dice en qué países se encontró la app, si se robó dinero ni quién está detrás. ESET describió el 17 de diciembre otra app para Android que usa el mismo fallo, GhostBroker; ninguna de las dos empresas las relaciona."
---

## Contexto

Un APK es el archivo con el que Android instala una app. Quien lo descarga de un sitio web prescinde de los controles de una tienda de apps.

Rootear un teléfono significa hacerse con el control de todo el sistema, por encima de las barreras que mantienen a una app lejos de los datos de las demás. Google clasifica el fallo usado aquí como de gravedad alta; está en la parte del núcleo de Android que se ocupa de la red.

## Qué pasó

El 30 de diciembre de 2026, Kaspersky publicó un aviso breve con imágenes de algunas de las páginas de phishing, en inglés y en español. La gente llegaba a ellas mientras buscaba una app de VPN.

En un dispositivo sin la corrección, dice Kaspersky, los atacantes podrían usar el fallo para obtener acceso root y después la línea de comandos de Android, una herramienta que recibe órdenes escritas. Con las claves privadas de un monedero de criptomonedas podrían sacar el dinero que contiene.

**El mismo fallo en otra app.** GhostBroker, que ESET describió el 17 de diciembre, venía de un sitio de inversión falso y usaba este fallo junto con otro. La app que describe Kaspersky se hace pasar por una VPN, y Kaspersky solo menciona este fallo. Ninguna de las dos empresas dice que estén relacionadas.

## A quién afecta

A quienes instalaron una app de VPN desde una de estas páginas, en cualquier tipo de dispositivo Android. El acceso root es posible donde el fallo sigue abierto. Las actualizaciones de seguridad llegan a los teléfonos en momentos distintos, y los modelos más antiguos pueden no recibirlas nunca, señala VPNCompare.

## Qué se puede hacer

- Comprobar el nivel de parche de seguridad. En muchos teléfonos está en Ajustes, Información del teléfono, Versión de Android, en la línea «Actualización de seguridad de Android»; los nombres varían según el fabricante. El del 5 de noviembre de 2026 o posterior incluye la corrección. El del 1 de noviembre, por sí solo, no la garantiza.
- Instalar apps solo de fuentes de confianza y no tocar enlaces de los que no se esté seguro, aconseja Kaspersky. Para las VPN, VPNCompare lo concreta así: desde Google Play o desde un enlace en el propio sitio web del proveedor, con la dirección bien comprobada, y no desde el primer botón de descarga de los resultados de búsqueda.
- Donde Google Play está bloqueado, queda el sitio web del propio proveedor. Ninguna de las dos fuentes dice qué hacer donde también ese está bloqueado. Una página de descarga encontrada con el buscador no sirve de sustituto: así fue como la app falsa llegó a la gente.
- Quien haya instalado hace poco una VPN desde un sitio web desconocido debería eliminarla y hacer un análisis de seguridad, aconseja VPNCompare. Si hay señales de que alguien tomó el control del teléfono, considera que restablecer los valores de fábrica es la opción más segura.
- También aconseja pasar el dinero de un monedero de criptomonedas a uno nuevo creado en otro dispositivo, y cambiar las contraseñas importantes desde otro dispositivo.

## Qué se discute o no se sabe

El texto de Kaspersky no da el nombre con el que apareció la app, así que no se puede buscar por su nombre en el teléfono. No dice si la app estuvo alguna vez en una tienda, si funciona como VPN ni si basta con eliminarla para poner fin a un ataque.

El fallo en sí no está en duda: figura en el boletín de Google, y ESET comprobó que GhostBroker lo usaba. VPNCompare, de donde proceden los consejos anteriores, dice que puede cobrar comisión por los enlaces de su sitio, que recomienda servicios de VPN.

## Fuentes

- Kaspersky, [Kaspersky finds a backdoor in a fake VPN app for Android](https://www.kaspersky.com/about/press-releases/kaspersky-finds-a-backdoor-in-a-fake-vpn-app-for-android), 30 de diciembre de 2026.
- Android Open Source Project, [Android Security Bulletin, November 2026](https://source.android.com/docs/security/bulletin/2026/2026-11-01), 2 de noviembre de 2026, actualizado el 22 de diciembre de 2026.
- VPNCompare, [Fake Android VPN App Can Take Over Phones and Steal Crypto Keys, Kaspersky Warns](https://www.vpncompare.co.uk/fake-android-vpn-app-kaspersky-warning/), 31 de diciembre de 2026.
- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17 de diciembre de 2026.
- Google, [Check & update your Android version](https://support.google.com/android/answer/7680439), leído el 1 de enero de 2027.
