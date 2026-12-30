---
title: "Google Play tuvo 215 apps maliciosas con unos 10 millones de instalaciones, según Zscaler"
date: 2026-12-17
categories: ["malware"]
params:
  head: "Google Play: 215 apps maliciosas, según Zscaler"
  source: "Zscaler ThreatLabz"
  link: "https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/"
  what: "Investigadores de la empresa de seguridad Zscaler encontraron en Google Play 215 apps maliciosas, instaladas en total unos 10 millones de veces entre julio de 2025 y junio de 2026, y las comunicaron a Google, dijo la empresa el 17 de diciembre. La mayoría eran adware o versiones de la familia de malware Joker. En algunos casos, quienes están detrás de Anatsa, un malware bancario, publicaron primero una app inofensiva y más tarde la volvieron maliciosa con una actualización. El informe describe también a atacantes que prueban la IA para escribir malware, para crear las páginas web que lo ofrecen y para averiguar qué hacer en un teléfono infectado."
  why: "Que una app figure en la tienda oficial no demuestra que sea segura, y una app que era inofensiva cuando se instaló puede cambiar con una actualización. El informe no nombra ninguna de las 215 apps, así que no sirve para comprobar el propio teléfono. Lo que sí se puede comprobar es qué accesos tienen las apps. El informe cuenta entre los de alto riesgo el acceso de accesibilidad, la lectura de notificaciones, los SMS, mostrarse sobre otras apps e instalar otras apps."
  disputed: "Zscaler vende productos de seguridad a organizaciones, y sus cifras sobre malware bloqueado proceden de su propio servicio en la nube, no de todos los teléfonos Android. En las fuentes no se encontró ninguna respuesta de Google a este informe. Los casos de IA son incipientes: el propio informe habla de experimentos, y su hallazgo sobre el malware BTMOB se basa en una sola muestra."
---

## Contexto

ThreatLabz es el equipo de investigación de Zscaler. Su informe de noviembre de 2025 contó 239 apps maliciosas en Google Play. En el nuevo informe hay dos conjuntos de números distintos. Uno es el recuento de apps en Google Play, de julio de 2025 a junio de 2026. El otro es el tráfico que Zscaler bloqueó para sus clientes, de septiembre de 2025 a agosto de 2026.

En ese tráfico, el malware para Android bloqueado bajó un 26,1 % respecto al año anterior, hasta casi 22 millones de transacciones. La actividad ligada al fraude financiero subió un 176,5 %.

## Qué pasó

En Google Play, el informe encontró:

- **Joker,** el 45,1 % de las amenazas. Sus operadores publican muchas apps mediante cuentas de desarrollador que han conseguido. Algunas versiones llevaban código oculto que se apodera de los códigos de inicio de sesión. Muchas apps de Joker se retiraron antes que en años anteriores.
- **Adware,** el 39,5 %, pero con el mayor número de instalaciones: más de 6 millones.
- **Apps clasificadas como FakeApp,** con más de 1,4 millones de instalaciones.
- **Anatsa,** con alrededor de 1 millón de instalaciones en relativamente pocas apps. En algunos casos, la primera versión no podía usar internet. Una actualización añadió ese permiso, y entonces la app podía descargar su parte maliciosa.

De las 215 apps, el 62,3 % estaba en la categoría de herramientas. Otras figuraban en personalización, fotografía y comunicación.

El informe da cuatro ejemplos de uso de la IA:

- Una muestra de BTMOB, un malware de control remoto que se alquila a delincuentes, preguntaba a un servidor qué modelos de IA y qué herramientas de control de dispositivos había disponibles. ThreatLabz lo interpreta como que sus desarrolladores están explorando la idea.
- Gangsta RAT, difundido en América Latina mediante apps que se hacían pasar por servicios bancarios y de protección contra el fraude, parece haberse escrito en parte con herramientas de programación con IA.
- Cientos de páginas web hechas con herramientas de IA, desde apuestas falsas hasta malware bancario, ofrecían apps para Android para descargar.
- PromptSpy, que ESET describió en febrero de 2026, envía a Gemini, de Google, una descripción de la pantalla y sigue sus instrucciones para evitar que lo cierren. ESET no lo había visto en los dispositivos de sus usuarios y dijo que podría ser solo una prueba de concepto. Pero no descartó un uso real: encontró un sitio web que probablemente había ofrecido el malware, y la campaña parece dirigida sobre todo a personas en Argentina.

## A quién afecta

El informe trata de Android, tanto de apps de Google Play como de apps instaladas desde páginas web. Estados Unidos (30,4 %) e India (24,8 %) suman más de la mitad de la actividad de malware que observó Zscaler, seguidos de México. Estas proporciones describen el tráfico que ve Zscaler, no el riesgo de cada usuario de Android en un país.

## Qué se puede hacer

Los consejos de Zscaler están escritos para organizaciones. Aplicados al teléfono de una persona, se resumen así:

- En los ajustes de Android, mirar qué apps tienen acceso de accesibilidad, pueden leer notificaciones, mostrarse sobre otras apps o instalar otras apps, y cuáles tienen el permiso de SMS. Quitarlo cuando la app no lo necesite.
- Volver a mirar cuando una app que ya se tiene pida uno de estos accesos después de una actualización.
- No instalar apps desde enlaces en mensajes de SMS, WhatsApp o Telegram, desde anuncios ni desde sitios web que no se conozcan.
- Desconfiar de una página que diga qué ajustes de Android hay que cambiar tras una descarga, y de los mensajes sobre puntos de recompensa, avisos del banco, reembolsos o impuestos que empujen a actuar.

ESET añade que Google Play Protect, activado por defecto en los dispositivos con los servicios de Google Play, protege frente a las versiones conocidas de PromptSpy.

## Qué se discute o no se sabe

El informe no dice si se han retirado las 215 apps. El número de instalaciones no muestra cuántas personas resultaron perjudicadas.

## Fuentes

- Zscaler ThreatLabz, [ThreatLabz 2026 Mobile Report: How AI Is Reshaping Android Malware](https://www.zscaler.com/blogs/security-research/threatlabz-2026-mobile-report-how-ai-reshaping-android-malware), 17 de diciembre de 2026.
- Help Net Security, [Cybercriminals find new ways to weaponize AI in Android malware](https://www.helpnetsecurity.com/2026/12/24/zscaler-ai-powered-android-malware-report/), 24 de diciembre de 2026.
- ESET, [PromptSpy ushers in the era of Android threats using GenAI](https://www.welivesecurity.com/en/eset-research/promptspy-ushers-in-era-android-threats-using-genai/), 19 de febrero de 2026.
- Zscaler ThreatLabz, [Industry Attacks Surge, Mobile Malware Spreads: The ThreatLabz 2025 Mobile, IoT & OT Report](https://www.zscaler.com/blogs/security-research/industry-attacks-surge-mobile-malware-spreads-threatlabz-2025-mobile-iot-ot), 5 de noviembre de 2025.
