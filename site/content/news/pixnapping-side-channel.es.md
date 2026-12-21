---
title: "Pixnapping: una app de Android sin permisos podía leer las pantallas de otras apps"
date: 2025-10-13
categories: ["flaws"]
params:
  source: "Pixnapping researchers"
  link: "https://www.pixnapping.com/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/"
  what: "Investigadores universitarios mostraron que una app maliciosa sin permisos puede reconstruir lo que muestran otras apps, píxel a píxel, incluidos códigos de verificación en dos pasos, en teléfonos Pixel 6 a 9 y Galaxy S25. El parche de Google de septiembre de 2025 se eludió, y estaba prevista otra corrección."
  why: "No necesita ningún permiso, así que una lista de permisos no lo revelaría. Los investigadores dicen que no saben si se usa en ataques reales."
  disputed: "Google dijo a The Register, según cuentan los investigadores, que publicaría un parche adicional en el boletín de seguridad de Android de diciembre de 2025. No se sabe si ataques reales usan la técnica."
---

## Contexto

En Android, se supone que una app no ve lo que otras apps muestran en la pantalla a menos que el usuario se lo permita, por ejemplo concediendo la grabación de pantalla. Un canal lateral es una forma indirecta de averiguar secretos, como medir cuánto tarda una operación. Los investigadores que están detrás de Pixnapping habían encontrado antes GPU.zip, un canal lateral en el hardware gráfico que filtra información sobre lo que se está dibujando.

## Qué pasó

Investigadores de la Universidad de California en Berkeley, la Universidad de Washington, la Universidad de California en San Diego y la Universidad Carnegie Mellon publicaron Pixnapping el 13 de octubre de 2025, con un artículo para la ACM Conference on Computer and Communications Security de ese mes. Es una clase de ataques que permite a una app maliciosa de Android leer en secreto lo que muestran otras apps o sitios web.

La app maliciosa abre la app objetivo, por ejemplo Google Authenticator, para que se dibuje su contenido; coloca ventanas semitransparentes sobre píxeles elegidos y les aplica la función de desenfoque de ventanas de Android; y mide el tiempo de dibujo mediante el canal lateral GPU.zip para averiguar el color de cada píxel, uno a uno. Después, el reconocimiento de texto sobre los píxeles recuperados reconstruye el contenido, como si la app hubiera hecho una captura de pantalla que no debería haber hecho. El artículo de los investigadores cifra la tasa de filtración en 0,6 a 2,1 píxeles por segundo, suficiente para robar los códigos de verificación en dos pasos de Google Authenticator en menos de 30 segundos mientras oculta el ataque al usuario. Los investigadores recuperaron datos de Gmail y de cuentas de Google en el navegador y de Signal, Google Authenticator, Venmo y Google Maps.

Los investigadores avisaron a Google el 24 de febrero de 2025. Google calificó el fallo de gravedad alta y le asignó CVE-2025-48561. Su parche del boletín de seguridad de Android de septiembre de 2025 limitó cuántas actividades puede desenfocar una app, pero los investigadores encontraron una forma de sortearlo, que Google también calificó de gravedad alta. Un portavoz de Google dijo a The Register que el parche de septiembre «mitiga parcialmente» el problema y que llegaría un parche adicional en el boletín de diciembre de 2025. Por separado, los investigadores encontraron una forma de que una app sepa qué otras apps están instaladas, que Google calificó de gravedad baja y cerró como «Won't fix (Infeasible)».

## A quién afecta

Los investigadores demostraron el ataque en los Google Pixel 6, 7, 8 y 9 y el Samsung Galaxy S25, con Android 13 a 16. No han confirmado si están afectados los dispositivos de otros fabricantes, pero dicen que los mecanismos en que se basa suelen estar disponibles en todos los dispositivos Android. Cualquier app puede llevarlo a cabo, incluso una sin ningún permiso. Se puede robar cualquier cosa visible en la pantalla de la app objetivo; los secretos guardados que nunca se muestran, no.

## Qué se puede hacer

El consejo de los investigadores a los usuarios es instalar los parches de seguridad de Android en cuanto estén disponibles. No conocen ninguna forma de que los desarrolladores de apps protejan a sus usuarios.

## Qué se discute o no se sabe

No se sabe si Pixnapping se usa en ataques reales; Google dijo a The Register que no había visto pruebas de explotación en ataques reales. A octubre de 2025, ningún fabricante de chips gráficos se había comprometido a corregir el canal lateral GPU.zip. Uno de los investigadores dijo a The Register que Google seguía trabajando en correcciones completas y que los investigadores desconocían su estado. El boletín de seguridad de Android de Google de diciembre de 2025, leído para esta noticia, no menciona CVE-2025-48561, así que las fuentes leídas no muestran con qué identificador se publicó la corrección adicional ni si cierra el ataque.

## Fuentes

- Investigadores de Pixnapping, [Pixnapping Attack](https://www.pixnapping.com/), última actualización el 13 de octubre de 2025.
- Alan Wang y otros, [Pixnapping: Bringing Pixel Stealing out of the Stone Age](https://www.pixnapping.com/pixnapping.pdf), el artículo de los investigadores para ACM CCS 2025.
- BleepingComputer, [informe sobre el ataque Pixnapping](https://www.bleepingcomputer.com/news/security/new-android-pixnapping-attack-steals-mfa-codes-pixel-by-pixel/), octubre de 2025.
- The Register, [Android Pixnapping attack can capture app data like 2FA info](https://www.theregister.com/2025/10/13/android_pixnapping_attack_captures_2fa_codes/), 13 de octubre de 2025.
- Android, [Android Security Bulletin, December 2025](https://source.android.com/docs/security/bulletin/2025-12-01), publicado el 1 de diciembre de 2025.
