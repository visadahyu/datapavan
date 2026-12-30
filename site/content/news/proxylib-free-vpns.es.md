---
title: "Apps de VPN gratuitas en Google Play convertían en secreto los teléfonos en proxies"
date: 2024-03-26
categories: ["vpns", "malware"]
params:
  head: "VPN gratuitas convertían en secreto los teléfonos en proxies"
  source: "BleepingComputer (on HUMAN's research)"
  link: "https://www.bleepingcomputer.com/news/security/free-vpn-apps-on-google-play-turned-android-phones-into-proxies/"
  source2: "Malwarebytes"
  link2: "https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies"
  what: "Los investigadores de HUMAN enumeraron 28 apps de Google Play, 17 de ellas VPN gratuitas, que convertían dispositivos Android en nodos de proxy mediante una biblioteca de código oculta, PROXYLIB, que un SDK llamado LumiApps también puede cargar. Las apps se retiraron de Google Play, y Malwarebytes dice que Play Protect protege ahora a los usuarios frente a PROXYLIB."
  why: "Una VPN gratuita puede usar tu conexión para el tráfico de otras personas, y puede que las únicas señales sean una conexión lenta o sitios bloqueados."
  disputed: "El vínculo con el vendedor de proxies Asocks es una valoración de la propia HUMAN, y no está claro cuánto sabían los desarrolladores de las apps."
---

## Contexto

Una red de proxies residenciales vende el uso de las conexiones a internet de personas corrientes, para que el tráfico de sus clientes parezca venir de direcciones domésticas. Malwarebytes señala que los delincuentes usan estas redes para fraude publicitario, password spraying y credential stuffing. The Hacker News añade que algunas de estas redes se construyen engañando a la gente para que instale apps que hacen que sus dispositivos formen parte de la red.

## Qué pasó

El equipo Satori de HUMAN, una empresa de seguridad, encontró 28 apps en Google Play con una biblioteca de código oculta, a la que llamó PROXYLIB, que convertía los teléfonos en los que funcionaban en nodos de proxy. Malwarebytes informa de que 17 de las 28 eran VPN gratuitas.

Las apps contactaban con un servidor remoto, incorporaban el teléfono a la red de proxies y atendían las peticiones que llegaban de ella, sin que el usuario lo supiera, informa The Hacker News.

HUMAN encontró también un SDK, LumiApps, que puede usarse para cargar PROXYLIB. Los creadores de apps podían integrarlo en sus apps, y The Hacker News informa de que LumiApps también permitía a cualquiera subir el archivo de instalación de una app, incluso de una app legítima, para que se le añadiera el SDK. HUMAN encontró cientos de apps en repositorios de terceros que parecían usar LumiApps, informa Malwarebytes. HUMAN vinculó además PROXYLIB con Asocks, una empresa que vende acceso a nodos de proxy, informa Malwarebytes.

Tras la investigación de HUMAN, las 28 apps se retiraron de Google Play. Malwarebytes dice que Google Play Protect, activado por defecto en los dispositivos Android con los servicios de Google Play, protege ahora automáticamente a los usuarios frente a PROXYLIB.

## A quién afecta

Los usuarios de Android que instalaron una de las 28 apps de Google Play, la mayoría VPN gratuitas, o una de las apps modificadas con el SDK de LumiApps desde sitios de terceros.

## Qué se puede hacer

Malwarebytes aconseja desinstalar cualquiera de las apps de la lista instalada antes de que se retiraran de Google Play, no instalar apps desde sitios web de terceros y no instalar VPN gratuitas. Señala que los afectados podrían notar internet lento, porque otros usan su ancho de banda, y que los sitios web podrían bloquear en algún momento su dirección IP.

## Qué se discute o no se sabe

El vínculo con Asocks es una valoración de HUMAN, que dijo a Help Net Security que la sostiene con un alto grado de confianza. También señaló que el sitio web de Asocks no da información sobre cómo obtiene sus proxies residenciales. No está claro cuánto sabía el desarrollador de cada app: HUMAN dice que un desarrollador podía usar LumiApps sin saber lo que hacía en segundo plano. Las fuentes no dicen cuántos teléfonos se incorporaron, y The Hacker News cuenta 29 apps, no 28.

## Fuentes

- Help Net Security, [Apps secretly turning devices into proxy network nodes removed from Google Play](https://www.helpnetsecurity.com/2024/03/26/smartphone-apps-proxy-network/), 26 de marzo de 2024.
- Malwarebytes, [Free VPN apps turn Android phones into criminal proxies](https://www.malwarebytes.com/blog/news/2024/04/free-vpn-apps-turn-android-phones-into-criminal-proxies), 1 de abril de 2024.
- The Hacker News, [Malicious Apps Caught Secretly Turning Android Phones into Proxies for Cybercriminals](https://thehackernews.com/2024/04/malicious-apps-caught-secretly-turning.html), 1 de abril de 2024.
