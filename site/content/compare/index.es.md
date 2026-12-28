---
title: "¿Qué hace cada herramienta de privacidad para Android?"
description: "Datapavan, TrackerControl, PCAPdroid, εxodus, NetGuard y RethinkDNS, una al lado de otra: qué muestra, bloquea y cuesta cada una, y cuándo conviene más otra."
wide: true
---

Seis herramientas de código abierto muestran lo que hacen las apps en un teléfono Android, y cada una se ocupa de una
parte distinta. Esta página las pone una al lado de otra. **Una de ellas, Datapavan, la hacemos nosotros, así que
tenlo en cuenta al leer.** Lo que dice de las demás viene de las páginas de sus propios creadores y de su código
publicado, leídos dos veces el 23 de diciembre de 2026, y está enlazado más abajo. Si una línea es incorrecta o está
desactualizada, [avísanos](https://github.com/visadahyu/datapavan/issues) y la corregiremos.

## Cuál elegir

- **Para ver con qué empresas de rastreo contactan tus apps, y bloquear esas empresas de forma sencilla:**
  TrackerControl, desde F-Droid o GitHub.
- **Para examinar el tráfico en sí,** conexión por conexión, o guardarlo para estudiarlo: PCAPdroid.
- **Para consultar una app antes de instalarla:** los informes de εxodus, en tu navegador.
- **Para cortarle a una app el acceso a internet:** NetGuard.
- **Para tener lo máximo en una sola app** (DNS cifrado con listas de bloqueo, un firewall y WireGuard): RethinkDNS.
- **Para ver a qué puede acceder cada app, cuánto envía y si una app de VPN que Datapavan conoce lleva una clave oficial, y
  para que te guíen hasta los ajustes que permiten limitarlo, con una app que por su parte no tiene acceso a internet:**
  Datapavan Basic.
- **Para ver a dónde se conectan tus apps mientras tu herramienta para eludir bloqueos sigue funcionando al lado, en su modo
  proxy:** Datapavan Advanced. Es en sí una VPN, así que una herramienta que funcione como VPN se detiene cuando activas
  Datapavan Advanced.

Puedes usar más de una. Solo una app a la vez puede ocupar el espacio de VPN de Android, pero Datapavan Basic y los
informes de εxodus no lo usan.

## En qué va por detrás Datapavan

Datapavan es la más joven de las seis. Sus dos ediciones son versiones preliminares: nadie ajeno al proyecto ha revisado
todavía su código ni su seguridad. La mantiene una sola persona. Todavía no está ni en Google Play ni en F-Droid. Solo
se prueba en teléfonos Samsung y en emuladores de Android. Datapavan Advanced 0.2.2 corrige cinco debilidades de la
0.2.1, algunas no del todo: si tienes esa versión, actualiza, por favor. [El registro de
cambios](https://github.com/visadahyu/datapavan/blob/main/CHANGELOG.md) dice, en «Security», qué queda abierto. Desde
entonces hemos encontrado dos fallos que la 0.2.2 todavía tiene, descritos allí en «Known»: cuando su VPN se vuelve a
establecer, por ejemplo, al dejar una app fuera, una parte de lo que las apps descargan en ese momento puede ir por
fuera de la VPN, y esa descarga puede quedarse parada para siempre. La próxima versión corrige los dos. Datapavan
Advanced bloquea los hosts de rastreadores conocidos y nada más: no hay bloqueo por app ni listas propias. Si eso es lo
que necesitas, elige una de las otras.

## Una al lado de otra

| | Datapavan Basic | Datapavan Advanced | TrackerControl | PCAPdroid | εxodus | NetGuard | RethinkDNS |
|---|---|---|---|---|---|---|---|
| Lee el código de las apps en busca de rastreadores | En el teléfono | En el teléfono | En el teléfono | No | En su servidor; la app descarga los informes | No | No |
| Muestra cuánto envió cada app | Sí, según el recuento de Android | Sí | No | Sí, mientras captura | No | Sí, si lo activas | Sí |
| Muestra a dónde se conecta cada app | No | Sí | Sí, las empresas de rastreo; todos los hosts si activas el registro | Sí, mientras captura | No | Sí, si lo activas; el registro completo es de pago | Sí |
| Bloquea | No | Rastreadores conocidos, si lo activas | Rastreadores, según listas, o todo el acceso a internet de una app; bloquea menos en la versión de Google Play | De pago: por app, dominio o dirección, y hosts maliciosos | No | Por app; por dirección, de pago; según una lista de hosts, no en la versión de Google Play | Por app, dominio o dirección, y según listas; en la versión de Google Play, listas solo a través de su servidor DNS |
| Descifra el tráfico | Nunca | Nunca | No | Sí, con un complemento y un certificado; para la mayoría de las apps, solo con root | No | No | No se describe |
| Comprueba que una app de VPN es auténtica | Sí, las apps que conoce | Sí, las apps que conoce | No | No | No | No | No |
| Usa el espacio de VPN de Android | No | Sí | Sí | Sí, pero no con root | No | Sí | Sí |
| Funciona junto a otra herramienta de VPN o proxy | Sí | Una herramienta en modo proxy; o WireGuard propio | WireGuard propio, o un proxy SOCKS5 para TCP | Con root; sin root, un proxy SOCKS5 para TCP | Sí | Un proxy SOCKS5 para TCP | WireGuard propio, varios a la vez; proxies SOCKS5 y HTTP |
| Tiene permiso de internet | No | Sí | Sí | Sí | Sí | Sí | Sí |
| Qué envía por sí misma, tal como viene | Nada | Los nombres que buscan tus apps, cifrados siempre que responda una vía cifrada, a servidores DNS que puedes cambiar; y cada vez que se inicia su VPN, una petición de clave, que muestra a uno de esos servidores tu dirección, pero ningún nombre | Nada sobre tus apps; descarga su lista de rastreadores | Nada | La lista de tus apps instaladas, después de que aceptes | Nada sobre tus apps | Los nombres que buscan tus apps, cifrados, a servidores DNS que puedes cambiar; sus ajustes mencionan otros envíos |
| Guarda un historial en el teléfono | De lo que cambiaste, nunca de las conexiones | De lo que cambiaste; de las conexiones solo si lo activas | De los rastreadores contactados, hasta que lo borres | Solo lo que guardas | Los últimos informes | Si lo activas | Sí, siete días, salvo que lo cambies |
| Necesita root | No | No | No | No; hace más con root | No | No | No |
| Precio | Gratis | Gratis | Gratis | Gratis; el firewall, la detección de malware y un formato de archivo son de pago | Gratis | Gratis; el registro completo, las reglas por dirección y otros extras son de pago | Gratis; su propio servicio de VPN es de pago |
| Licencia | Apache 2.0 | Apache 2.0 | GPL 3 | GPL 3 o posterior | GPL 3 | GPL 3 o posterior | Apache 2.0 |
| Dónde conseguirla | Su sitio, GitHub | Su sitio, GitHub | F-Droid, IzzyOnDroid, GitHub; reducida en Google Play | Google Play, F-Droid, GitHub | Google Play, F-Droid, GitHub; los informes, en la web | GitHub, F-Droid; reducida en Google Play | F-Droid, GitHub, su sitio; reducida en Google Play |
| Versión de Android más antigua | 10 | 10 | 6 | 6 | 7 | 6 | 6 |
| Primera versión | 2026 | 2026 | 2019 | 2019 | 2018 | 2015 | 2020 |
| Revisión de seguridad por otros | Ninguna todavía | Ninguna todavía | Ninguna encontrada | Ninguna encontrada | Ninguna encontrada | Ninguna encontrada | Ninguna todavía, según sus preguntas frecuentes |
| Versión leída | 0.2.2 | 0.2.2 | 2026.11.01 | 2.0.5 | 3.4.1 | 2.337 | 0.5.8 |

«Tal como viene» significa con los ajustes que tiene justo después de instalarla. «Ninguna encontrada» significa que
no encontramos ninguna mencionada en las páginas del propio creador, no que no exista. Otras dos apps comprueban
claves de firma y poco más: [Verified Apps](https://github.com/privacyguides/verified-apps-android) y
[AppVerifier](https://github.com/soupslurpr/AppVerifier); los certificados que conoce Datapavan están [en una página
aparte](../genuine-vpn/).

## Las demás, una por una

**TrackerControl** busca rastreadores conocidos en el código de tus apps y muestra con qué empresas de rastreo contacta cada
una, y en qué países. La versión de Google Play, TrackerControl Slim, analiza lo mismo pero solo bloquea lo que una única
lista, la de DuckDuckGo, indica que se puede bloquear sin riesgo, así que usa la versión de F-Droid o GitHub. Por diseño, no
descifra el tráfico.
([Código fuente y README](https://github.com/TrackerControl/tracker-control-android),
[F-Droid](https://f-droid.org/en/packages/net.kollnig.missioncontrol.fdroid/))

**PCAPdroid** es la que más muestra sobre una sola conexión, y puede guardar el tráfico en un archivo que leen herramientas
como Wireshark. Es la única de las seis que ofrece descifrar el tráfico, para quienes prueban apps: hacen falta un
complemento y un certificado y, para la mayoría de las apps, un teléfono con root. Con root también funciona junto a otra
VPN.
([README](https://github.com/emanuele-f/PCAPdroid), [guía del usuario](https://emanuele-f.github.io/PCAPdroid/))

**εxodus** es el sitio web de una organización sin fines de lucro que lee el código de las apps en su propio servidor
y publica lo que encuentra. Tanto TrackerControl como Datapavan usan su lista de rastreadores. Su app para Android no
lee ningún código en el teléfono: después de que aceptes, envía la lista de tus apps instaladas al servidor y muestra
los informes que hay, a veces de una versión distinta de la tuya.
([Informes](https://reports.exodus-privacy.eu.org/), [la app](https://github.com/Exodus-Privacy/exodus-android-app))

**NetGuard** es la más antigua, un firewall para cada app, con reglas que pueden depender del Wi-Fi, de los datos
móviles y de si la pantalla está encendida. Bloquear una app es gratis. Su lista de hosts bloqueados no está en la
versión de Google Play.
([README](https://github.com/M66B/NetGuard), [preguntas
frecuentes](https://github.com/M66B/NetGuard/blob/master/FAQ.md))

**RethinkDNS** es la que más hace en una sola app: DNS cifrado, listas de bloqueo, un firewall para apps, dominios y
direcciones, y varios túneles WireGuard a la vez. La versión de Google Play no tiene listas de bloqueo en el teléfono.
Sus ajustes tienen interruptores para las demás cosas que pregunta a servidores, como los iconos de los sitios y quién
gestiona una dirección.
([README](https://github.com/celzero/rethink-app), [preguntas frecuentes](https://rethinkdns.com/faq))

Hay otras buenas herramientas. Esta página se limita a las de código abierto que muestran lo que hacen tus apps; [la
página principal](../) compara por tipo de herramienta, y entre ellas están App Tracking Protection de DuckDuckGo y
AdGuard.
