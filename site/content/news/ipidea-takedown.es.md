---
title: "Google interrumpe la actividad de IPIDEA, una red de proxies basada en apps comunes"
date: 2026-01-29
categories: ["malware", "data"]
params:
  head: "IPIDEA: Google frena una red de proxies en apps comunes"
  source: "Google Threat Intelligence Group"
  link: "https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network"
  source2: "iTnews"
  link2: "https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262"
  what: "Google emprendió acciones legales contra IPIDEA e identificó más de 600 apps de Android cuyo código se conectaba a ella, a menudo mediante SDK que pagaban a los desarrolladores por descarga. Los teléfonos de sus usuarios podían transportar tráfico de desconocidos. Google dice que Play Protect, en los dispositivos certificados, ahora avisa sobre las apps que se sabe que los usan y las elimina."
  why: "Una app que elegiste para otra cosa puede prestar tu conexión a otros, y ese tráfico queda vinculado a tu dirección IP."
  disputed: "IPIDEA niega haber operado o controlado nunca una red de bots y dice que Google no se puso en contacto con ella antes. Admite que se puede abusar de las redes abiertas y que algunos revendedores no aplican del todo sus controles de clientes."
---

## Contexto

Una red de proxies residenciales vende el uso de conexiones domésticas a internet corrientes: el tráfico de un cliente sale por el teléfono, el ordenador o la caja de televisión de alguien y parece venir de la dirección de ese hogar. El Grupo de Inteligencia de Amenazas de Google (GTIG) explica que estas redes necesitan código que funcione en millones de dispositivos de consumo. Ese código llega precargado en los dispositivos, a través de apps que llevan código de proxy oculto o a través de apps que pagan a la gente por su «ancho de banda sobrante».

## Qué pasó

El 29 de enero de 2026, GTIG dijo que Google y sus socios habían actuado esa semana contra IPIDEA, que considera una de las mayores redes de proxies residenciales del mundo. Google emprendió acciones legales para retirar dominios usados para controlar dispositivos y encaminar tráfico a través de ellos, y dominios usados para comercializar los productos de IPIDEA; compartió detalles técnicos de los kits de software de IPIDEA con plataformas, fuerzas del orden e investigadores; e hizo que Google Play Protect avisara a los usuarios de las apps que se sabe que contienen estos kits, las eliminara y bloqueara nuevas instalaciones. GTIG cree que esto redujo en millones el conjunto de dispositivos a disposición de los operadores.

GTIG dice que las mismas personas controlan una serie de marcas de proxy y VPN que parecen independientes, y varios kits de desarrollo de software (SDK) que los desarrolladores pueden integrar en sus apps a cambio de dinero, normalmente por descarga: Castar SDK, Earn SDK, Hex SDK y Packet SDK. Cuando una app contiene uno de estos kits, el dispositivo se convierte en un nodo de salida de la red, mientras la app sigue haciendo su trabajo normal. GTIG encontró más de 600 apps de Android, de varias fuentes de descarga, con código que se conecta a los servidores de control de la red; la mayoría eran utilidades, juegos y apps de contenidos corrientes. Algunas apps de VPN gratuitas de los mismos operadores, como Galleon VPN y Radish VPN, también unían dispositivos a la red sin informar con claridad. GTIG encontró además 3075 archivos de Windows que contactaban con la red.

GTIG dice que los kits de IPIDEA ayudaron a sumar dispositivos a botnets como BadBox 2.0, Aisuru y Kimwolf, y que en una semana de enero de 2026 vio a más de 550 grupos de amenazas usar nodos de salida de IPIDEA para ocultar su actividad.

## A quién afecta

Las personas con apps que llevan estos kits, en Android y otros sistemas, y los dueños de dispositivos no certificados, como cajas de televisión, con software de proxy oculto. GTIG dice que estos usuarios prestan su dirección a actividades de otros, lo que puede hacer que los marquen o los bloqueen, y que por su dispositivo pasa tráfico que no controlan; su análisis comprobó que el proxy de IPIDEA también enviaba tráfico a los propios dispositivos, lo que puede exponer a otros dispositivos de la misma red doméstica.

## Qué se puede hacer

GTIG aconseja desconfiar mucho de las apps que pagan por el «ancho de banda no utilizado» o por «compartir tu internet»; usar tiendas de apps oficiales; revisar los permisos de las apps de VPN y de proxy de terceros; mantener activado Google Play Protect; y comprar dispositivos conectados, como cajas de televisión, a fabricantes de confianza, comprobando si el dispositivo está certificado por Play Protect.

## Qué se discute o no se sabe

IPIDEA, que según iTnews forma parte de Jiangsu Aidi Information Technology, respondió con un comunicado en su sitio web. Dijo que nunca ha gestionado ni controlado una botnet ni lo hará, negó ser el operador o el proveedor tecnológico de BadBox 2.0 y dijo que GTIG no se puso en contacto con ella antes de publicar. Dijo que las apps que usan su SDK deben avisar a los usuarios en el primer inicio de que su dispositivo puede actuar como nodo de salida, y que comprueba la identidad de sus clientes, aunque admitió que algunos revendedores no aplican esas comprobaciones con rigor. Reconoció que cualquier red abierta puede ser objeto de abuso. GTIG señala que el solapamiento entre redes de proxies dificulta el recuento y la atribución exactos. iTnews informó el 4 de febrero de 2026 de que el sitio web corporativo de IPIDEA había dejado de estar accesible.

## Fuentes

- Google Threat Intelligence Group, [No Place Like Home Network: Disrupting the World's Largest Residential Proxy Network](https://cloud.google.com/blog/topics/threat-intelligence/disrupting-largest-residential-proxy-network), 29 de enero de 2026.
- iTnews, [Global proxy operator IPIDEA denies Google's malicious intent allegations](https://www.itnews.com.au/news/global-proxy-operator-ipidea-denies-googles-malicious-intent-allegations-623262), 30 de enero de 2026, actualizado el 4 de febrero de 2026.
