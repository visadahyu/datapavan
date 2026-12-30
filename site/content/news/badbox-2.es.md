---
title: "El FBI advierte sobre BADBOX 2.0: millones de dispositivos domésticos infectados, algunos antes de la compra"
date: 2025-06-05
categories: ["malware"]
params:
  head: "BADBOX 2.0: el FBI alerta de millones de aparatos infectados"
  source: "FBI Internet Crime Complaint Center"
  link: "https://www.ic3.gov/PSA/2025/PSA250605"
  source2: "Google"
  link2: "https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/"
  what: "El FBI dijo que millones de dispositivos, como cajas de TV y proyectores, se sumaron a la red de bots BADBOX 2.0 por software instalado antes de la venta o por apps exigidas durante la configuración. Google, que dice que la red de bots infectó más de 10 millones de dispositivos Android no certificados, demandó a los operadores."
  why: "Ese software puede estar ahí antes de que abras la caja de un dispositivo, y los dispositivos infectados terminan en servicios de proxy que usan delincuentes."
  disputed: "Lo que Google afirma sobre los operadores son alegaciones de su demanda."
---

## Contexto

BADBOX se dio a conocer por primera vez en 2023: dispositivos Android vendidos con malware de puerta trasera ya instalado. Los investigadores de Satori de HUMAN Security y sus socios entorpecieron su funcionamiento, y el gobierno alemán desmanteló parte de su infraestructura en diciembre de 2024. El 5 de marzo de 2025, HUMAN informó de un sucesor, BADBOX 2.0, al que llamó la mayor botnet de dispositivos de televisión conectada infectados jamás descubierta.

## Qué pasó

HUMAN descubrió que BADBOX 2.0 empieza con una puerta trasera en dispositivos de consumo de bajo coste, que permite a los operadores cargar módulos de fraude a distancia. La puerta trasera llega de tres maneras: preinstalada en el dispositivo, descargada de un servidor de mando cuando el dispositivo arranca por primera vez, o descargada por los usuarios desde tiendas de apps de terceros. Los operadores usaban los dispositivos para fraude publicitario, mediante anuncios ocultos y ventanas de navegador ocultas, para fraude de clics y como proxies residenciales, vendiendo acceso a la dirección IP de un dispositivo sin permiso de su dueño. HUMAN señaló que los operadores pueden enviar a los dispositivos el código que quieran. Identificó más de un millón de dispositivos infectados.

El 5 de junio de 2025, el Centro de Denuncias de Delitos en Internet del FBI publicó un aviso de servicio público. Advertía de que los delincuentes acceden a las redes domésticas a través de dispositivos comprometidos como cajas de streaming de televisión, proyectores digitales, sistemas de infoentretenimiento añadidos al coche y marcos de fotos digitales, ya sea porque el dispositivo traía software malicioso antes de la compra o porque descargó apps necesarias con puertas traseras, normalmente durante la configuración. El FBI dijo que la botnet está formada por millones de dispositivos infectados, que la mayoría se fabricaron en China y que los dispositivos infectados pueden pasar a formar parte de servicios de proxy residencial usados para actividades delictivas.

El 17 de julio de 2025, Google dijo que había demandado a los operadores de la botnet ante un tribunal federal de Nueva York. Dijo que BADBOX 2.0 había comprometido más de 10 millones de dispositivos no certificados que ejecutan el Android Open Source Project, que carece de las protecciones de seguridad de Google, y que había actualizado Google Play Protect para bloquear automáticamente las apps asociadas a BADBOX. The Hacker News informa de que la demanda se dirige contra 25 personas o entidades de China, sin dar sus nombres.

## A quién afecta

HUMAN dice que los dispositivos infectados son tabletas, cajas de televisión, proyectores y dispositivos similares más baratos, sin marca y no certificados, que ejecutan el Android Open Source Project, no dispositivos con Android TV OS ni dispositivos Android certificados por Play Protect. Vio tráfico vinculado a BADBOX 2.0 desde 222 países y territorios; más de un tercio de los dispositivos infectados que observó estaban en Brasil, seguido de Estados Unidos, México y Argentina.

## Qué se puede hacer

El FBI enumera señales que pueden indicar un dispositivo infectado: un dispositivo que exige desactivar Google Play Protect, un dispositivo de streaming de televisión genérico anunciado como desbloqueado o capaz de mostrar contenido gratis, un dispositivo de una marca irreconocible, un dispositivo Android que no está certificado por Play Protect, tiendas de apps sospechosas y tráfico de internet sin explicación. Insta a revisar los dispositivos de la red doméstica y a considerar desconectar los sospechosos, a evitar las apps de tiendas no oficiales que anuncian streaming gratis y a mantener actualizados el software y el firmware.

## Qué se discute o no se sabe

El FBI señala que un solo indicio no demuestra por sí mismo una actividad maliciosa. Las afirmaciones sobre los operadores son alegaciones de Google en su demanda, no conclusiones de un tribunal. Las cifras varían según la fuente y la fecha: más de un millón de dispositivos en el informe de HUMAN de marzo de 2025, más de 10 millones en el anuncio de la demanda de Google en julio de 2025.

## Fuentes

- FBI Internet Crime Complaint Center, [Home Internet Connected Devices Facilitate Criminal Activity (I-060525-PSA)](https://www.ic3.gov/PSA/2025/PSA250605), 5 de junio de 2025.
- Google, [We're taking legal action against the BadBox 2.0 botnet](https://blog.google/innovation-and-ai/technology/safety-security/google-taking-legal-action-against-the-badbox-20-botnet/), 17 de julio de 2025.
- HUMAN Security, [HUMAN Exposes BADBOX 2.0 Scheme Infecting 1 Million Off-Brand Android Open Source Project Devices](https://finance.yahoo.com/news/human-exposes-badbox-2-0-110000595.html), comunicado de prensa, 5 de marzo de 2025.
- CSO Online, [Badbox Android botnet disrupted through coordinated threat hunting](https://www.csoonline.com/article/3840157/badbox-android-botnet-disrupted-through-coordinated-threat-hunting.html), 6 de marzo de 2025.
- The Hacker News, [BADBOX 2.0 Botnet Infects 1 Million Android Devices for Ad Fraud and Proxy Abuse](https://thehackernews.com/2025/03/badbox-20-botnet-infects-1-million.html), 18 de marzo de 2025.
- heise online, [Badbox 2.0: One million infected devices in the botnet](https://www.heise.de/en/news/Badbox-2-0-One-million-infected-devices-in-the-botnet-10327412.html), 25 de marzo de 2025.
- The Hacker News, [Google Sues 25 Chinese Entities Over BADBOX 2.0 Botnet Affecting 10M Android Devices](https://thehackernews.com/2025/07/google-sues-25-chinese-entities-over.html), 18 de julio de 2025.
