---
title: "GhostBroker, malware para Android de una falsa web de inversión, puede rootear el teléfono sin preguntar"
date: 2026-12-17
categories: ["malware", "flaws"]
params:
  head: "GhostBroker: malware Android que puede rootear el teléfono"
  source: "ESET"
  link: "https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html"
  what: "ESET informó el 17 de diciembre de que AuroraEx, una plataforma de inversión en línea que considera fraudulenta, reparte una app para Android, GhostBroker, que intenta hacerse con el control total del teléfono en cuanto se abre. La app lleva 133 perfiles de ataque para distintos teléfonos y versiones del sistema y usa dos fallos conocidos del núcleo de Android, el kernel de Linux. Donde un ataque funciona, activa sin preguntar los accesos que necesita, transmite la pantalla a sus operadores y les permite tocar y escribir. El mismo sitio ofrece malware para iPhone, DarkSwordBroker, disfrazado de una VPN gratuita llamada AuraTunnel, que busca los datos de monederos de criptomonedas y el almacén de contraseñas del iPhone."
  why: "En un teléfono donde el ataque funciona no aparecen los avisos de consentimiento habituales de Android: una vez abierta la app, la persona solo ve un sitio de inversión. Los dos fallos están corregidos en los teléfonos Android con el nivel de parche de seguridad del 5 de noviembre de 2026 o posterior. ESET dice que GhostBroker nunca estuvo en Google Play, y que Play Protect, activado por defecto en los teléfonos con los servicios de Google Play, detiene las versiones que conoce."
  disputed: "ESET no pudo determinar a cuántas personas alcanzó ni dónde; por sus pocas detecciones y el registro solo con invitación, cree que la campaña puede ser bastante dirigida. The Hacker News dice que no está claro si algún teléfono llegó a quedar comprometido. ESET no probó el ataque al iPhone en versiones de iOS corregidas y sin corregir. Ninguna de las dos fuentes recoge una respuesta de AuroraEx."
---

## Contexto

Android mantiene cada app en su propio espacio cerrado, apartada de los datos de las demás. Rootear un teléfono significa obtener derechos de administrador sobre todo el sistema, lo que elimina esa barrera.

En el fraude conocido como «pig butchering», se convence a personas para que metan dinero en una plataforma de inversión falsa, se les muestran ganancias inventadas y después descubren que no pueden retirar nada. ESET cree que AuroraEx es uno de esos montajes. La plataforma funciona al menos desde mayo de 2025, y en octubre de 2025 el sitio de reseñas de brókeres BrokersView concluyó que parecía una estafa.

## Qué pasó

En octubre de 2026, según ESET, los operadores de la plataforma dijeron a los usuarios que unos hackers la habían atacado, suspendieron las retiradas de fondos y anunciaron una app móvil como remedio. El 29 de octubre ofrecieron la app en su propio sitio web, y al día siguiente dijeron que la versión web se cerraría. ESET cree que estas historias fueron muy probablemente pretextos para lograr que la gente instalara el malware. Descubrió la app para Android el 2 de noviembre y publicó su análisis el 17 de diciembre de 2026.

GhostBroker muestra el sitio de inversión mientras ataca el teléfono en segundo plano. Usa dos fallos, conocidos como GhostLock (CVE-2026-43499) y Dirty Frag (CVE-2026-43284). Si obtiene permisos de root:

- activa su propio servicio de accesibilidad, que puede leer la pantalla e introducir texto;
- se convierte en administrador del dispositivo, lo que dificulta desinstalarlo;
- se autoriza a sí mismo a capturar la pantalla y la transmite con scrcpy, una herramienta legítima para duplicar la pantalla, sin el aviso de consentimiento ni el indicador habituales;
- recibe toques, deslizamientos y texto de sus operadores, mediante una copia modificada del proyecto de código abierto vitRemote.

ESET advierte de que los operadores podrían conseguir así contraseñas, PIN y códigos de un solo uso, y mover dinero desde apps bancarias y de monederos. El acceso root se pierde al reiniciar el teléfono, pero mientras la app siga instalada puede volver a atacar. Forzar la detención de la app no pone fin necesariamente a la transmisión.

La app para iPhone funciona como VPN, pero también intenta recoger el llavero, donde iOS guarda las contraseñas, además de la app Notas de Apple y los datos de más de 150 apps de monederos de criptomonedas.

## A quién afecta

Los perfiles de GhostBroker cubren modelos de Samsung, Google, vivo e iQOO, OPPO, Xiaomi, Redmi y OnePlus, algunos de ellos de gama alta reciente. El éxito depende del modelo, del firmware, de la versión del kernel y de si los fallos están corregidos. El malware para iPhone está escrito para saltarse su recogida principal de datos en iOS 17.8 o posterior dentro de la versión 17, en 18.7.2 o posterior dentro de la versión 18 y en 26.6.2 o posterior dentro de la versión 26. Los elementos en chino sugieren a ESET que las personas de habla china pueden estar entre los objetivos principales.

## Qué se puede hacer

ESET aconseja cautela ante las ofertas de inversión, no instalar apps de fuentes que no sean de confianza e instalar las últimas actualizaciones de seguridad. En Android, comprobar si para el teléfono está disponible el nivel de parche del 5 de noviembre de 2026 o uno posterior.

Para eliminar GhostBroker, ESET da este orden:

1. En los ajustes de seguridad del teléfono, buscar la lista de apps de administración del dispositivo y desactivar AURORAEX.
2. En los ajustes de accesibilidad, desactivar el servicio llamado vitRemote remote control.
3. Desinstalar la app y reiniciar el teléfono.

En un iPhone, eliminar la app AuraTunnel, quitar cualquier perfil de desarrollador que se instalara con ella y actualizar iOS.

Eliminarla no deshace un robo. ESET recomienda cambiar las contraseñas desde un dispositivo de confianza, usar el inicio de sesión en dos pasos, revisar los movimientos de las cuentas y pasar las criptomonedas a un monedero recién creado.

## Qué se discute o no se sabe

No se conoce el número de víctimas ni sus países. ESET sitúa el comienzo de la distribución de GhostBroker a finales de octubre de 2026, con confianza media. Cree que a los usuarios de iPhone pudo guiarlos en la instalación el servicio de atención al cliente de la plataforma, ya que el sitio no da instrucciones. El código de ataque parece proceder de proyectos públicos; ESET no tiene pruebas de que sus desarrolladores estén implicados.

## Fuentes

- ESET, [Trading in trouble: GhostBroker roots Android devices while DarkSwordBroker targets iOS](https://www.eset.com/blog/en/research/trading-trouble-ghostbroker-roots-android-devices-darkswordbroker-targets-ios/), 17 de diciembre de 2026.
- The Hacker News, [Investment Scam Spreads Android Rooting and iOS Malware Targeting 150+ Crypto Wallet Apps](https://thehackernews.com/2026/12/investment-scam-spreads-android-rooting.html), 21 de diciembre de 2026.
