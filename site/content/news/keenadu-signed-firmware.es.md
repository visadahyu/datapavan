---
title: "Hallan la puerta trasera Keenadu en firmware de tabletas Android con firma válida"
date: 2026-02-17
categories: ["malware"]
params:
  head: "Keenadu: puerta trasera en firmware firmado de tabletas"
  source: "Kaspersky Securelist"
  link: "https://securelist.com/keenadu-android-backdoor/118913/"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/"
  what: "Kaspersky encontró una puerta trasera integrada en el firmware de tabletas de Alldocube y otras sin nombrar, en imágenes con firmas válidas y en algunas actualizaciones inalámbricas. Da control remoto y se usa sobre todo para fraude publicitario. Kaspersky contó 13 715 usuarios que se toparon con ella o con sus módulos."
  why: "Una firma válida no significó que el firmware estuviera limpio: los investigadores creen que el código se añadió durante su compilación."
  disputed: "Alldocube ya había reconocido malware en un modelo y más tarde publicó un firmware que Kaspersky consideró limpio. Google dice que las apps afectadas de Play se eliminaron y que Play Protect bloquea las versiones conocidas."
---

## Contexto

El firmware de Android, el software con el que se entrega un dispositivo, lo firma su fabricante para que el dispositivo solo acepte actualizaciones auténticas. En abril de 2025, Kaspersky había informado de una versión de la puerta trasera Triada oculta en el firmware de dispositivos Android falsificados. Buscando amenazas similares, sus investigadores encontraron una nueva, a la que llamaron Keenadu.

## Qué pasó

El 17 de febrero de 2026, Securelist, de Kaspersky, publicó su análisis. Keenadu se aloja en libandroid_runtime.so, una biblioteca básica de Android, y desde ahí carga una copia de sí misma en cada app que se inicia en el dispositivo. Es un cargador de varias fases que da a sus operadores un control remoto sin restricciones. En varios casos, el firmware infectado llegó como actualización inalámbrica (OTA).

Kaspersky confirmó la puerta trasera en el firmware público de tabletas Alldocube, después de que los usuarios informaran de consultas de red sospechosas. En la iPlay 50 mini Pro, el firmware fechado el 18 de agosto de 2023 y todas las versiones posteriores que comprobó estaban infectadas, incluidas las publicadas después del comunicado público de Alldocube sobre malware en un modelo. Todas las imágenes tenían firmas digitales válidas. Kaspersky razona que comprometer un servidor de actualizaciones no habría bastado, porque un atacante también necesitaría las claves privadas de firma; concluye que lo más probable es que el código se añadiera durante la compilación del firmware, mediante una biblioteca maliciosa colocada en el código fuente del firmware con un nombre pensado para parecer un componente de MediaTek. Lo llama ataque a la cadena de suministro y dice que es posible que los fabricantes no lo supieran.

Las cargas útiles que obtuvo Kaspersky secuestran el buscador del navegador y envían a los atacantes las búsquedas escritas en la barra de direcciones de Chrome, ganan dinero con instalaciones de apps y hacen clic en anuncios a escondidas. Keenadu también se encontró integrado en apps del sistema de algunos dispositivos, entre ellas un servicio de reconocimiento facial y un launcher; en otras apps; y, como módulo de clics, en apps de cámaras inteligentes de Google Play que se habían descargado más de 300 000 veces. Kaspersky encontró un vínculo entre Keenadu y la botnet BADBOX, que descargaba el cargador de Keenadu, aunque cree que son botnets distintas. También confirmó vínculos entre BADBOX, Triada y Vo1d, pero dice que esos vínculos no demuestran por sí solos que Keenadu y Triada estén conectadas directamente.

## A quién afecta

Los dueños de tabletas con firmware infectado: Kaspersky encontró la puerta trasera en dispositivos de Alldocube y, según sus datos, en tabletas de otros fabricantes, a los que avisó pero a los que no nombra. Contó 13 715 usuarios en todo el mundo que se habían topado con Keenadu o sus módulos, la mayoría en Rusia, Japón, Alemania, Brasil y los Países Bajos. Los usuarios se han quejado de anuncios intrusivos y sonidos inexplicables en las tabletas infectadas.

## Qué se puede hacer

Kaspersky dice que la biblioteca infectada no se puede eliminar con las herramientas normales de Android sin que el dispositivo deje de arrancar. Aconseja buscar una actualización de firmware, ya que puede existir una versión limpia, y después revisar el dispositivo con un producto de seguridad fiable; instalar uno mismo un firmware limpio si el fabricante no ofrece ninguno, sabiendo que esto puede dejar el dispositivo inservible; y dejar de usar el dispositivo hasta que se sustituya el firmware. Si está infectada una app del sistema, sugiere cambiar a una app alternativa o evitar esa función. Una app infectada que haya instalado el usuario se puede desinstalar sin más.

## Qué se discute o no se sabe

Alldocube había reconocido antes la presencia de malware en uno de sus modelos de tableta, sin decir qué malware ni cómo. Más tarde publicó firmware nuevo y pidió a Kaspersky que lo revisara, y Kaspersky confirmó que esas versiones no estaban infectadas. Kaspersky avisó a Google de las apps de Play infectadas, y Google eliminó el malware. Kaspersky dice que Keenadu se usa por ahora sobre todo para fraude publicitario, pero no descarta que más adelante se use para robar credenciales. No se conocen los nombres de los otros fabricantes afectados.

## Fuentes

- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17 de febrero de 2026.
- BleepingComputer, [informe sobre la puerta trasera Keenadu en firmware de Android y apps de Google Play](https://www.bleepingcomputer.com/news/security/new-keenadu-backdoor-found-in-android-firmware-google-play-apps/), febrero de 2026.
