---
title: "iOS 27.3.1 corrige un fallo de la copia de seguridad quizá usado en ataques dirigidos contra iPhone"
date: 2026-12-21
categories: ["flaws"]
params:
  head: "iOS 27.3.1 corrige un fallo del iPhone quizá ya explotado"
  source: "Apple"
  link: "https://support.apple.com/en-us/150281"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html"
  what: "El 21 de diciembre, Apple publicó iOS 27.3.1 e iPadOS 27.3.1, que corrigen un fallo del componente de copias de seguridad de iPhone e iPad que, según Apple, puede haberse usado ya para atacar a personas concretas. Un archivo de base de datos manipulado podía hacer que el dispositivo ejecutara el código de un atacante (CVE-2026-145459). La misma actualización corrige un defecto en la comprobación de certificados, que podía permitir a quien controla la red interceptar el tráfico (CVE-2026-114015), y una filtración que podía mostrar a los sitios web la dirección IP de una persona con Relay privado activado (CVE-2026-145443)."
  why: "La comprobación del certificado es la forma en que un teléfono se asegura de que habla con el sitio o servicio auténtico, así que el fallo podía permitir que alguien con el control de la red se colocara entre ambos. Apple lo corrigió también para dispositivos más antiguos, en iOS e iPadOS 18.7.13, iPadOS 26.7.5 e iPadOS 17.7.12. Las páginas de esas versiones solo recogen esa corrección, no las otras dos."
  disputed: "Apple no dice quién fue atacado, por quién ni cuántas veces. The Hacker News deduce de la participación de Citizen Lab en la comunicación del fallo de copias de seguridad que puede haber software espía mercenario de por medio; Apple no lo dice. Que el fallo de los certificados lleve en los dispositivos desde 2018 es la estimación de un investigador externo. Tommy Mysk, uno de los dos investigadores acreditados por la filtración de Relay privado, dice que la 27.3.1 la corrige, pero que los ajustes de DNS del teléfono todavía pueden filtrarse."
---

## Contexto

Un zero-day es un fallo que los atacantes usaron antes de que existiera una corrección. Apple habla poco de estos casos: por norma, no comenta un problema de seguridad hasta que lo ha investigado y hay una corrección disponible.

TLS es el cifrado que protege en su recorrido el tráfico de la web y de las apps. Solo funciona si el teléfono comprueba el certificado, la prueba de que el otro lado es quien dice ser.

Relay privado forma parte de la suscripción de pago iCloud+. Envía el tráfico de Safari a través de dos intermediarios, para que los sitios web no vean la dirección IP de la persona.

## Qué pasó

El 21 de diciembre de 2026, Apple publicó tres correcciones en iOS 27.3.1 e iPadOS 27.3.1:

- **El fallo de las copias de seguridad** (CVE-2026-145459), en un componente llamado MobileBackup. Procesar una base de datos SQLite manipulada, un formato de archivo habitual para los datos de las apps, podía ejecutar el código de un atacante. Apple dice que tiene conocimiento de un informe según el cual el fallo puede haberse usado en «un ataque extremadamente sofisticado contra personas concretas seleccionadas» en versiones anteriores a iOS 27.3. Atribuye el hallazgo a Maddie Stone, de OpenAI, y a Bill Marczak, de Citizen Lab.
- **El fallo de los certificados** (CVE-2026-114015), en el componente boringssl. Apple dice que un atacante en una posición privilegiada de la red podría interceptar el tráfico. Alex Radocea, fundador de Supernetworks, estudió la corrección: cuando no se podía leer el primer certificado, el que identifica al sitio, el código seguía adelante y lo aceptaba de todos modos.
- **La filtración de Relay privado** (CVE-2026-145443), en WebKit, el motor de Safari. Un sitio web podía averiguar la dirección IP de una persona con Relay privado activado. Los investigadores Talal Haj Bakry y Tommy Mysk habían comunicado la misma filtración, que Apple corrigió en iOS 26.6.1; The Hacker News escribió el 15 de diciembre que había vuelto con iOS 27.3.

El 22 de diciembre, la agencia de ciberseguridad estadounidense CISA añadió el fallo de las copias de seguridad a su lista de fallos cuya explotación se conoce. The Hacker News dice que las agencias civiles federales de EE. UU. tienen hasta el 25 de diciembre para instalar la corrección.

## A quién afecta

- Las tres correcciones, en la 27.3.1: iPhone 11 y posteriores; iPad Pro de 12,9 pulgadas desde la 4.ª generación, iPad Pro de 11 pulgadas desde la 2.ª, iPad Air desde la 4.ª, iPad desde la 9.ª e iPad mini desde la 6.ª.
- Solo la corrección de los certificados, en iOS e iPadOS 18.7.13: iPhone XS, XS Max y XR, e iPad de 7.ª generación.
- Solo la corrección de los certificados, en iPadOS 26.7.5: iPad Pro de 12,9 pulgadas de 3.ª generación, iPad Pro de 11 pulgadas de 1.ª generación, iPad Air de 3.ª generación, iPad de 8.ª generación e iPad mini de 5.ª generación.
- Solo la corrección de los certificados, en iPadOS 17.7.12: iPad Pro de 12,9 pulgadas de 2.ª generación, iPad Pro de 10,5 pulgadas e iPad de 6.ª generación.

The Hacker News recoge correcciones del fallo de los certificados también en los sistemas de Apple para Mac, reloj, televisor y otros dispositivos.

## Qué se puede hacer

Instalar la actualización que se ofrezca para el dispositivo: la 27.3.1 o la versión de la lista anterior que corresponda a un modelo más antiguo. BleepingComputer aconseja hacerlo cuanto antes, aunque los ataques conocidos se dirigieran a pocas personas. La lista de Apple con las actualizaciones de ese día no incluye ninguna versión de iOS 26 para iPhone, solo una para iPad.

## Qué se discute o no se sabe

Apple no da detalles del ataque ni de sus objetivos. Que fuera software espía mercenario dirigido contra miembros de la sociedad civil es una deducción de The Hacker News, no palabra de Apple. Las páginas de Apple sobre las versiones anteriores no dicen si el fallo de las copias de seguridad o la filtración de Relay privado existen en ellas.

Radocea compara el fallo de los certificados con «goto fail», un fallo grave de Apple de 2014, y estima que lleva en los dispositivos desde 2018. Apple no da esa fecha ni dice que este fallo se haya explotado. Mysk dijo a The Hacker News que las consultas que resuelven por adelantado los nombres de los sitios siguen revelando los ajustes de DNS del iPhone después de la actualización.

## Fuentes

- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21 de diciembre de 2026.
- The Hacker News, [Apple Patches iPhone Zero-Day Vulnerability Suspected of Exploitation in Targeted Attacks](https://thehackernews.com/2026/12/apple-patches-iphone-zero-day.html), 22 de diciembre de 2026.
- Apple, [About the security content of iPadOS 26.7.5](https://support.apple.com/en-us/150282), 21 de diciembre de 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21 de diciembre de 2026.
- Apple, [About the security content of iPadOS 17.7.12](https://support.apple.com/en-us/150284), 21 de diciembre de 2026.
- Apple, [Apple security releases](https://support.apple.com/en-us/100100), consultado el 23 de diciembre de 2026.
- BleepingComputer, [Apple patches MobileBackup zero-day flaw exploited in attacks](https://www.bleepingcomputer.com/news/security/apple-patches-mobilebackup-zero-day-flaw-exploited-in-attacks/), 22 de diciembre de 2026.
- Supernetworks, [Apple TLS is bugged, yet again](https://www.supernetworks.org/pages/blog/never-a-boring-ssl), de Alex Radocea, 21 de diciembre de 2026.
- The Hacker News, [Apple iOS 27.3 Brings Back iCloud Private Relay Bug Exposing Real IP Addresses](https://thehackernews.com/2026/12/apple-ios-273-brings-back-icloud.html), 15 de diciembre de 2026.
- CISA, [CISA Adds Two Known Exploited Vulnerabilities to Catalog](https://www.cisa.gov/news-events/alerts/2026/12/22/cisa-adds-two-known-exploited-vulnerabilities-catalog), 22 de diciembre de 2026.
