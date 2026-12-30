---
title: "El software espía LANDFALL tuvo como objetivo teléfonos Samsung Galaxy mediante un fallo en el procesamiento de imágenes"
date: 2025-11-07
categories: ["spyware", "flaws"]
params:
  head: "LANDFALL: software espía contra teléfonos Samsung Galaxy"
  source: "Unit 42, Palo Alto Networks"
  link: "https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/"
  source2: "TechCrunch"
  link2: "https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/"
  what: "Unit 42, de Palo Alto Networks, encontró software espía para Android enviado en archivos de imagen malformados que usaban un fallo de Samsung, corregido en abril de 2025. Las muestras datan de julio de 2024. Su código apunta a grabaciones y al robo de ubicación, fotos y mensajes. Puede que la entrega no necesitara ningún toque; esto no está confirmado."
  why: "El fallo estaba en la propia biblioteca de imágenes de Samsung, y la corrección solo llegó a los teléfonos con una actualización de seguridad."
  disputed: "Unit 42 no lo ha atribuido a ningún proveedor ni gobierno. Se desconocen el desarrollador y el número de víctimas."
---

## Contexto

Los teléfonos decodifican las imágenes automáticamente, por ejemplo para mostrar una vista previa en un chat, así que un fallo en una biblioteca de imágenes puede permitir que una imagen manipulada ejecute código. En agosto de 2025, Apple corrigió CVE-2025-43300, un fallo en su tratamiento de las imágenes DNG, un formato de foto en bruto, que según se informó habían aprovechado atacantes; ese mes llamó la atención una cadena de exploits que afectaba a dispositivos de Apple y a WhatsApp. Buscando muestras de ese exploit para iOS, los investigadores de Unit 42, de Palo Alto Networks, encontraron otra cosa.

## Qué pasó

El 7 de noviembre de 2025, Unit 42 publicó su análisis de LANDFALL, un software espía para Android creado para los teléfonos Samsung Galaxy. Estaba oculto en archivos de imagen DNG malformados que aprovechaban CVE-2025-21042, un fallo de la biblioteca de procesamiento de imágenes de Samsung. Los archivos se habían subido a VirusTotal, un servicio de análisis de malware, a lo largo de 2024 y principios de 2025; los más antiguos son de julio de 2024. Sus nombres, como «WhatsApp Image 2025-02-10 at 4.54.17 PM.jpeg», sugieren que se enviaron por WhatsApp. Unit 42 no encontró ningún fallo desconocido en el propio WhatsApp.

El fallo se aprovechó en ataques reales antes de que Samsung lo corrigiera en abril de 2025, tras informes de ataques. En septiembre de 2025, Samsung corrigió un segundo fallo en la misma biblioteca, CVE-2025-21043. Unit 42 califica LANDFALL de nivel comercial. La parte que analizó, un cargador, puede recoger datos del dispositivo y de la SIM y cargar más componentes; su código apunta a la grabación del micrófono y de las llamadas, el seguimiento de la ubicación y la obtención de fotos, contactos, registro de llamadas, mensajes, archivos e historial de navegación. Unit 42 no obtuvo las fases posteriores, así que estas capacidades se leyeron en el código y no todas se vieron funcionando.

## A quién afecta

Los teléfonos Samsung Galaxy. El código del software espía nombra las series Galaxy S22, S23 y S24, el Z Fold4 y el Z Flip4. Itay Cohen, de Unit 42, dijo a TechCrunch que el fallo también pudo estar presente en otros modelos Galaxy y afectar a Android 13 a 15. Los datos de VirusTotal apuntan a posibles objetivos en Irak, Irán, Turquía y Marruecos; el CERT nacional de Turquía, USOM, catalogó como maliciosas direcciones IP de los servidores de LANDFALL. Unit 42 lo describe como actividad dirigida en Oriente Medio, y Cohen lo calificó de ataque de precisión contra personas concretas, no de malware distribuido de forma masiva.

## Qué se puede hacer

Unit 42 dice que el fallo está parcheado desde abril de 2025, así que no hay un riesgo vigente para los usuarios actuales de Samsung, y que la corrección de septiembre de 2025 añade protección frente a este tipo de ataque.

## Qué se discute o no se sabe

Unit 42 no pudo atribuir LANDFALL a un proveedor de software espía o a un gobierno conocidos. Señala que sus servidores y patrones de dominio se parecen a los de Stealth Falcon, un grupo visto anteriormente atacando a personas en Oriente Medio, y que el software espía se llama a sí mismo «Bridge Head», un nombre que varias empresas de software espía usan para sus cargadores, pero dice que ninguna de las dos cosas es un vínculo directo. No está confirmado que la entrega no necesitara ningún toque de la víctima: Unit 42 dice que posiblemente se usó una entrega sin clic. No se sabe quién desarrolló el software espía ni a cuántas personas se atacó. Samsung no respondió a TechCrunch.

## Fuentes

- Unit 42, Palo Alto Networks, [LANDFALL: New Commercial-Grade Android Spyware in Exploit Chain Targeting Samsung Devices](https://unit42.paloaltonetworks.com/landfall-is-new-commercial-grade-android-spyware/), 7 de noviembre de 2025.
- TechCrunch, ['Landfall' spyware abused zero-day to hack Samsung Galaxy phones](https://techcrunch.com/2025/11/07/landfall-spyware-abused-zero-day-to-hack-samsung-galaxy-phones/), 7 de noviembre de 2025.
