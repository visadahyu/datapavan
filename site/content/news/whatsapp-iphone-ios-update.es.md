---
title: "WhatsApp dejará de funcionar en enero en los iPhone con un iOS vulnerable"
date: 2026-12-16
categories: ["flaws", "malware"]
params:
  head: "WhatsApp dejará de funcionar en iPhone con iOS vulnerable"
  source: "WhatsApp Help Center"
  link: "https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/"
  what: "Una página del servicio de ayuda de WhatsApp actualizada en diciembre de 2026 dice que, a partir de enero, la app dejará de funcionar en los iPhone que tengan una versión vulnerable de iOS hasta que se actualice iOS. Los equipos de seguridad de WhatsApp encontraron malware que infecta los iPhone con versiones antiguas de iOS, y basta con visitar un sitio web infectado. WhatsApp ya cierra la sesión de las personas cuyas cuentas muestran indicios de una intrusión y avisa a otras dentro de la app. Actualizar WhatsApp no resuelve el problema, porque el fallo está en iOS."
  why: "WhatsApp dice que los atacantes pueden apoderarse de cualquier app de un teléfono infectado, así que el peligro va más allá de WhatsApp. El remedio es la actualización de Apple, que existe incluso para modelos tan antiguos como el iPhone 6s. Conviene hacer antes una copia de seguridad y no eliminar WhatsApp para liberar espacio: se puede perder el historial de chats."
  disputed: "La página de WhatsApp no dice qué versiones de iOS considera vulnerables, cuántas personas fueron atacadas ni quién está detrás. No da ningún día de enero y solo lleva la nota «Updated December 2026» (actualizado en diciembre de 2026); el texto más antiguo que se encontró con la frase sobre enero es una guía del 16 de diciembre. WABetaInfo, un sitio que sigue a WhatsApp, enumera versiones; la página de WhatsApp no ofrece esa lista."
---

## Contexto

Dos kits de ataque listos para usar, Coruna y DarkSword, atacan los iPhone a través de páginas web. Coruna funciona en iOS 13.0 a 17.2.1 y DarkSword en iOS 18.4 a 18.7. La página de WhatsApp no nombra ningún kit, pero The Hacker News informa de que un portavoz de WhatsApp señaló estos dos como la principal preocupación.

El fundador de Telegram, Pavel Durov, había hecho una advertencia parecida el 27 de noviembre: abrir un sitio web puede bastar para que a uno lo hackeen. Dijo que Telegram la estaba enviando a sus usuarios con versiones antiguas de iOS.

## Qué pasó

El 30 de noviembre de 2026, el responsable de WhatsApp, Kunal Shah, pidió a los usuarios de iPhone que actualizaran iOS. El servicio de ayuda decía entonces que todos los que tuvieran una versión vulnerable tendrían que actualizar «over the coming weeks» (en las próximas semanas). Ahora la página dice «From January» (a partir de enero): con una versión vulnerable, WhatsApp dejará de funcionar hasta que se haga la actualización. Las cuentas en riesgo inmediato pueden ver cerrada su sesión antes, y las cuentas nuevas también necesitarán una versión segura de iOS.

WABetaInfo informa de que el aviso dentro de la app aparece en la parte superior de la pestaña «Chats».

## A quién afecta

A los iPhone cuyo iOS no se ha actualizado. WABetaInfo da por vulnerables estas versiones: iOS 15 a 15.8.6, 16.0 a 16.7.14, 17 a 17.4.4 y 18.4 a 18.7.6.

Las versiones más recientes de la lista de Apple, consultada el 25 de diciembre de 2026, son:

- iOS 27.3.1 para el iPhone 11 y posteriores;
- iOS 18.7.13 para el iPhone XS, XS Max y XR;
- iOS 16.7.16 para el iPhone 8, 8 Plus y X;
- iOS 15.8.8 para el iPhone 6s, el iPhone 7 y el primer iPhone SE.

Un iPhone 6 o anterior ya no puede usar WhatsApp, según una guía de Digital Boom, porque la app necesita iOS 15.5 o posterior.

## Qué se puede hacer

- Hacer primero una copia de seguridad. Apple aconseja hacer una copia del dispositivo en iCloud o en un ordenador antes de actualizar. WhatsApp también puede guardar los chats por su cuenta: Ajustes, «Chats», «Copia de seguridad», «Realizar copia ahora». Eso sí, para una copia de los chats en iCloud, la página de WhatsApp incluye entre las condiciones tener el iOS más reciente.
- En el iPhone, abrir Ajustes, «General», «Actualización de software» e instalar la actualización que se ofrezca. Digital Boom advierte de que no se debe tocar un enlace a una «actualización de iOS» en un chat, un SMS o un correo.
- Si falta espacio, mirar en Ajustes, «General», «Almacenamiento del iPhone» y eliminar las apps, fotos o vídeos que ya no se necesiten. WhatsApp dice que no se elimine WhatsApp ni sus datos, porque se puede perder el historial de chats. El iPhone también se puede actualizar con un ordenador.
- Si por ahora no se puede instalar la actualización, Apple sugiere el modo de aislamiento, si el iPhone lo tiene. La página de Apple de abril de 2026 dice que protege de los ataques web notificados entonces incluso con software antiguo, pero que aun así hay que actualizar iOS lo antes posible. La página de WhatsApp no dice que con ese modo la app siga funcionando.
- En WhatsApp, revisar los dispositivos vinculados y activar la verificación en dos pasos.

## Qué se discute o no se sabe

WhatsApp no nombra el fallo y solo dice que está en iOS y no en WhatsApp. La página dice «January» sin indicar el año; enero de 2027 se deduce de su nota «Updated December 2026».

Los intervalos de WABetaInfo son su propia lista y no coinciden con los que dan los investigadores para los dos kits. Si está instalado el iOS más reciente y el aviso sigue ahí, dice WABetaInfo, es posible que Apple ya no ofrezca actualizaciones de seguridad para ese iPhone.

## Fuentes

- WhatsApp Help Center, [How to protect your account from malware](https://faq.whatsapp.com/239772381906374/?cms_platform=iphone&lang=en), actualizado en diciembre de 2026, consultado el 25 de diciembre de 2026.
- BleepingComputer, [WhatsApp blocks logins on iPhones running older iOS versions](https://www.bleepingcomputer.com/news/security/whatsapp-blocks-logins-on-iphones-running-older-ios-versions/), 2 de diciembre de 2026.
- WhatsApp Help Center, [About prompts to update iOS version on WhatsApp](https://faq.whatsapp.com/2360246068136496/?cms_platform=iphone&lang=en), actualizado en diciembre de 2026, consultado el 25 de diciembre de 2026.
- The Hacker News, [WhatsApp to Force iPhone Users to Update iOS as Website-Based Malware Attacks Spread](https://thehackernews.com/2026/12/whatsapp-to-force-iphone-users-to.html), 1 de diciembre de 2026.
- WABetaInfo, [WhatsApp sends a security alert for users on older iOS versions](https://wabetainfo.com/whatsapp-sends-a-security-alert-for-users-on-older-ios-versions/), 3 de diciembre de 2026.
- Apple, [Apple security releases](https://support.apple.com/en-us/100100), consultado el 25 de diciembre de 2026.
- Apple, [Update iOS to protect your iPhone from web attacks](https://support.apple.com/en-us/126776), 14 de abril de 2026.
- Apple, [Update your iPhone or iPad](https://support.apple.com/en-us/118575), consultado el 25 de diciembre de 2026.
- WhatsApp Help Center, [How to back up your chat history](https://faq.whatsapp.com/481135090640375/?cms_platform=iphone&lang=en), consultado el 25 de diciembre de 2026.
- Digital Boom, [WhatsApp Says iOS Update Required: Fix It Before January](https://adigitalboom.com/guides/whatsapp-ios-update-required/), 16 de diciembre de 2026.
- Pavel Durov, [mensaje en Telegram](https://t.me/durov/575), 27 de noviembre de 2026.
