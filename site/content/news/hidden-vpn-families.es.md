---
title: "Un estudio vincula en tres familias apps de VPN con más de 700 millones de descargas"
date: 2025-08-14
categories: ["vpns", "flaws"]
params:
  head: "Apps de VPN con más de 700 millones de descargas: 3 familias"
  source: "Mixon-Baca, Knockel and Crandall (FOCI 2025)"
  link: "https://petsymposium.org/foci/2025/foci-2025-0008.php"
  source2: "Help Net Security"
  link2: "https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/"
  what: "Unos investigadores vincularon en tres familias, que parecen empresas independientes, apps de VPN para Android con más de 700 millones de descargas combinadas en Google Play. Algunas comparten contraseñas escritas en el código que, según el artículo, podrían permitir a un atacante descifrar el tráfico."
  why: "Una app de VPN ve todo tu tráfico, y su ficha en la tienda puede no mostrar quién la gestiona ni hasta qué punto te protege."
  disputed: "Help Net Security aclaró después que no todos los proveedores estudiados ocultan deliberadamente quién es su dueño. Por otra parte, el desarrollador de Snap VPN dijo al Tech Transparency Project en 2025 que opera de forma independiente y no tiene ninguna afiliación con Qihoo 360."
---

## Contexto

Una app de VPN transporta todo el tráfico de internet de un teléfono, así que sus usuarios tienen que confiar en quien la gestiona. Informes anteriores, de VPN Pro y después del Tech Transparency Project (TTP), habían vinculado a varios proveedores de VPN aparentemente independientes, entre ellos Innovative Connecting, Autumn Breeze y Lemon Clove, con un único propietario y con Qihoo 360, una empresa de seguridad china que Estados Unidos sancionó en junio de 2020. Shadowsocks, un protocolo que usan muchas de estas apps, se diseñó para eludir la censura, no para mantener privado el tráfico, como señalan los investigadores.

## Qué pasó

En un artículo presentado en el taller FOCI 2025, Benjamin Mixon-Baca, de la Universidad Estatal de Arizona, Jeffrey Knockel, de Citizen Lab y el Bowdoin College, y Jedidiah Crandall, de la Universidad Estatal de Arizona, estudiaron apps de VPN populares para Android. A partir de registros mercantiles, el código de las apps y su tráfico de red, agruparon a proveedores aparentemente distintos en tres familias, cuyas apps suman más de 700 millones de descargas en Google Play.

- **Familia A:** Innovative Connecting, Autumn Breeze y Lemon Clove, con ocho apps, entre ellas Turbo VPN, VPN Proxy Master, Snap VPN y VPN Monster. Las apps tenían un código casi idéntico y compartían servidores. Llevaban una contraseña de Shadowsocks escrita en el código, cifrada con ajustes débiles y obsoletos. Los investigadores demostraron que alguien que conozca esa contraseña y pueda observar el tráfico entre la app y su servidor puede descifrarlo. Incluso sin el permiso de ubicación, las apps buscaban el código postal de la dirección IP pública del usuario y lo enviaban a un servidor de Firebase, aunque sus políticas de privacidad decían que no recogen ninguna dirección.
- **Familia B:** cinco proveedores con ocho apps, entre ellas Global VPN, XY VPN y Super Z VPN. Solo admiten Shadowsocks, eligen una de 14 contraseñas escritas en el código, y todos sus servidores están en una misma empresa de alojamiento. Las políticas de privacidad de dos de estas apps mencionan expresamente a Innovative Connecting.
- **Familia C:** dos proveedores, detrás de X-VPN y Fast Potato VPN, que comparten un protocolo de túnel propio, la misma clave precompartida y las mismas protecciones del código.

Las apps de las tres familias también eran vulnerables a un ataque en el que alguien en la red puede deducir con quién se comunica el teléfono. Help Net Security informó sobre el artículo el 19 de agosto de 2025.

## A quién afecta

Los usuarios de las apps de Android mencionadas de Google Play, en cualquier país. Los investigadores señalan que, con una contraseña escrita en el código, las comunicaciones de los usuarios pueden quedar más expuestas a quien escuche que sin ninguna VPN. También encontraron tres de las apps analizadas sin vínculos aparentes con otras VPN.

## Qué se puede hacer

Los investigadores aconsejan que, por ahora, los usuarios eviten Shadowsocks de estos proveedores hasta que corrijan los problemas, y que quienes valoren la privacidad eviten Shadowsocks de forma más general, también en estas apps, porque no se diseñó para la privacidad. Añaden que los proveedores de VPN que usan Shadowsocks deberían ser francos con los usuarios sobre sus riesgos.

## Qué se discute o no se sabe

El 29 de agosto de 2025, Help Net Security modificó su artículo para aclarar que no todos los proveedores que trataba ocultan deliberadamente quién es su propietario, y que los investigadores no encontraron vínculos ocultos entre todas las apps estudiadas. En junio de 2025, Autumn Breeze, que figura como desarrolladora de Snap VPN en Google Play, dijo al TTP que está constituida en Singapur, que «opera de forma independiente» y que «no tiene ninguna vinculación con Qihoo 360». El TTP escribe que Qihoo 360 adquirió en algún momento Autumn Breeze y al parecer la vendió en 2020, poco después de las sanciones, pero que los registros de Autumn Breeze seguían mencionando a un directivo cuyo nombre coincide con el de una persona que dirigió la unidad de seguridad móvil de Qihoo 360. El artículo no dice si los proveedores corrigieron los problemas después de su publicación.

## Fuentes

- Benjamin Mixon-Baca, Jeffrey Knockel y Jedidiah R. Crandall, [Hidden Links: Analyzing Secret Families of VPN Apps](https://petsymposium.org/foci/2025/foci-2025-0008.php), Free and Open Communications on the Internet (FOCI) 2025, número 2, páginas 18–27.
- Help Net Security, [Android VPN apps used by millions are covertly connected AND insecure](https://www.helpnetsecurity.com/2025/08/19/android-vpn-apps-used-by-millions-are-covertly-connected-and-insecure/), 19 de agosto de 2025, actualizado el 29 de agosto de 2025.
- Tech Transparency Project, [Spot Check: Apple and Google Still Have a Chinese VPN Problem](https://www.techtransparencyproject.org/articles/spot-check-apple-and-google-still-have-a-chinese-vpn-problem), 12 de junio de 2025.
