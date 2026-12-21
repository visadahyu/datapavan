---
title: "Apps de VPN gratuitas en Google Play convertían en secreto los teléfonos en proxies"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "Los investigadores de HUMAN enumeraron 28 apps de Google Play, 17 de ellas VPN gratuitas, que convertían dispositivos Android en nodos de proxy mediante una biblioteca de código oculta, PROXYLIB, que LumiApps ofreció más tarde también a los creadores de apps como SDK de monetización. Google retiró las 28 y dijo que Play Protect las desactiva."
  why: "Una VPN gratuita puede usar tu conexión para el tráfico de otras personas, y puede que las únicas señales sean una conexión lenta o sitios bloqueados."
  disputed: "El vínculo con el vendedor de proxies Asocks es una valoración de la propia HUMAN, y no está claro cuánto sabían los desarrolladores de las apps."
---

## Contexto

Una red de proxies residenciales vende el uso de las conexiones a internet de personas corrientes, para que el tráfico de sus clientes parezca venir de direcciones domésticas. HUMAN, una empresa de seguridad, señala que los delincuentes usan estas redes para ocultar ataques de password spraying, fraude publicitario y credential stuffing, y que algunas de estas redes se construyen metiendo código oculto en apps que la gente instala sin saberlo.

## Qué pasó

En mayo de 2023, investigadores de una empresa de medición, IAS, descubrieron que una app de VPN gratuita, Oko VPN, convertía los teléfonos en los que funcionaba en nodos de proxy; Google la retiró de Google Play. A partir de ahí, el equipo Satori de HUMAN encontró otras 28 apps en Google Play con la misma biblioteca de código oculta, a la que llamó PROXYLIB, y publicó sus hallazgos el 26 de marzo de 2024. Malwarebytes informa de que 17 de las 28 eran VPN gratuitas.

Cuando una de estas apps se iniciaba, registraba el teléfono en un servidor de control y abría una conexión permanente a través de la cual se reenviaba el tráfico web de otras personas, sin que el usuario lo supiera. El código se reiniciaba cuando lo hacía el teléfono y se ejecutaba como servicio en primer plano para mantenerse activo.

Desde finales de mayo de 2023, HUMAN vio una versión posterior ofrecida como SDK de «monetización» por LumiApps, que usaba la misma infraestructura de servidores. Los creadores de apps podían integrarlo en sus apps, y cualquiera podía subir el archivo de instalación de una app para que se le añadiera el SDK, sin el código fuente. HUMAN encontró cientos de apps que lo contenían en repositorios de apps de terceros, en su mayoría versiones modificadas de apps conocidas, y varios desarrolladores que lo habían puesto en apps de Google Play. HUMAN encontró también pruebas que vinculan PROXYLIB con Asocks, una empresa que vende proxies residenciales: vio peticiones a Asocks salir a través de su propio teléfono de prueba infectado.

Tras la investigación de HUMAN, Google retiró las 28 apps de Google Play. HUMAN dice que Google Play Protect, activado por defecto en los dispositivos Android con los servicios de Google Play, protege ahora a los usuarios frente a PROXYLIB y puede avisar de esas apps o bloquearlas incluso cuando vienen de fuera de Google Play.

## A quién afecta

Los usuarios de Android que instalaron una de las 28 apps de Google Play, la mayoría VPN gratuitas, o una de las apps modificadas con el SDK de LumiApps desde sitios de terceros. La lista de nombres de paquete de HUMAN incluye apps como com.okovpn.app, com.yellowflashvpn, com.fastflyvpn y com.turbotunnelvpn. HUMAN comprobó que la versión para iOS de Oko VPN no era maliciosa.

## Qué se puede hacer

Malwarebytes aconseja desinstalar cualquiera de las apps de la lista instalada antes de que se retiraran de Google Play, no instalar apps desde sitios web de terceros y no instalar VPN gratuitas. Señala que los afectados podrían notar internet lento, porque otros usan su ancho de banda, y que los sitios web podrían bloquear en algún momento su dirección IP. HUMAN remite a Google Play Protect, activado por defecto en los dispositivos con los servicios de Google Play.

## Qué se discute o no se sabe

El vínculo con Asocks es una valoración de HUMAN: dice que cree que los operadores venden el acceso a través de Asocks. El sitio web de Asocks no da información sobre cómo obtiene sus proxies residenciales, señala HUMAN. No está claro cuánto sabía el desarrollador de cada app: el servicio de LumiApps permitía a cualquiera añadir el SDK a una app existente. El informe de HUMAN no indica cuántos teléfonos se incorporaron.

## Fuentes

- BleepingComputer, [informe sobre las apps de VPN gratuitas de Google Play que convertían los teléfonos en proxies](https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/), marzo de 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1 de abril de 2024.
- HUMAN Satori Threat Intelligence, [PROXYLIB and LumiApps Transform Mobile Devices into Proxy Nodes](https://www.humansecurity.com/learn/blog/satori-threat-intelligence-alert-proxylib-and-lumiapps-transform-mobile-devices-into-proxy-nodes/), 26 de marzo de 2024.
