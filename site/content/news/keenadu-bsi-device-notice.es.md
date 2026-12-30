---
title: "La BSI de Alemania avisa a los dueños de dispositivos Android infectados con Keenadu con una ventana emergente enviada a través del propio malware"
date: 2026-12-16
categories: ["malware"]
params:
  head: "Keenadu: Alemania avisa a dueños de Android infectados"
  source: "BSI"
  link: "https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html"
  source2: "BfDI"
  link2: "https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html"
  what: "La BSI, la Oficina Federal de Seguridad de la Información de Alemania, dijo el 16 de diciembre que por primera vez avisa a las personas directamente en sus dispositivos infectados. El caso es Keenadu, un malware de Android que viene preinstalado, sobre todo en tabletas baratas de fabricantes poco conocidos, y que puede descargar más malware para fraude publicitario, captura de búsquedas y acceso completo al dispositivo. En mayo, la BSI ordenó a los proveedores de internet alemanes redirigir el tráfico del malware a servidores de la propia BSI, lo que dejó fuera a los atacantes. A través de ese canal, la BSI envió órdenes al malware para que mostrara un aviso, que según ella no toca ningún dato del dispositivo, y publicó el código fuente del aviso. La medida se acordó con el BfDI, el comisionado federal de protección de datos."
  why: "La BSI dice que su ventana emergente significa que el dispositivo está infectado, y añade que una auténtica no pide hacer clic en ningún enlace, ni contraseñas, ni datos bancarios, y que puede comprobarse en el propio sitio web de la BSI. No limpia el dispositivo: Keenadu está en el firmware, así que no basta con un análisis antivirus ni con restablecer el estado de fábrica, y solo una actualización de firmware limpia del fabricante lo elimina. Hasta entonces, la BSI aconseja no usar el dispositivo y cambiar desde otro dispositivo las contraseñas usadas en él."
  disputed: "No se encontró ninguna disputa. La BSI no da ninguna cifra de dispositivos infectados ni nombra fabricantes o modelos. Dice que no lee ningún dato de los dispositivos, aunque guarda registros de sus conexiones, con sus direcciones IP, durante un máximo de tres meses."
---

## Contexto

Keenadu es una puerta trasera que Kaspersky describió en febrero de 2026. Se integra en el firmware de algunas tabletas Android durante la compilación del firmware, así que está presente antes de que se venda el dispositivo, y permite a sus operadores controlar el dispositivo a distancia. La Oficina Federal de Seguridad de la Información de Alemania (BSI) la describe como malware de Android que viene preinstalado sobre todo en tabletas baratas de fabricantes poco conocidos y que puede descargar más malware para fraude publicitario en línea, captura de búsquedas y acceso completo al dispositivo.

## Qué pasó

El 16 de diciembre de 2026, la BSI anunció que, por primera vez, está informando a las personas de una infección por malware directamente en sus dispositivos infectados. La BSI redirige el tráfico entre los dispositivos infectados y los servidores de control de los atacantes a servidores propios, una técnica llamada sinkholing. Dice que, gracias a ello, los atacantes ya han perdido el acceso al malware y que por esta vía no se puede cargar más malware. La BSI detecta los intentos de conexión y los remite a los proveedores de internet correspondientes, para que avisen a sus clientes.

Además, desde el 16 de diciembre de 2026 aparece un aviso en los dispositivos afectados. La BSI dice que mostrarlo no supone ningún acceso a los datos del dispositivo. dpa, según publicó teltarif, describe el aviso como un mensaje de advertencia en rojo que se muestra en alemán y en inglés. La medida se tomó de acuerdo con el Comisionado Federal de Protección de Datos y Libertad de Información (BfDI) y con el apoyo de Deutsche Telekom Security.

## A quién afecta

Los dueños de dispositivos Android infectados con Keenadu cuyo tráfico llega a los servidores de la BSI a través de proveedores de internet alemanes, sobre todo personas con tabletas baratas de fabricantes poco conocidos. Kaspersky encontró Keenadu en el firmware de tabletas de varias marcas, entre ellas la iPlay 50 mini Pro de Alldocube, y contó 13 715 usuarios en todo el mundo que se habían topado con Keenadu o sus módulos, la mayoría en Rusia, Japón, Alemania, Brasil y los Países Bajos.

## Qué se puede hacer

La BSI dice que los dispositivos afectados solo se pueden limpiar instalando una actualización de firmware limpia, y que hasta entonces se debe dejar de usar el dispositivo. Pide a quien vea el aviso que lea los pasos siguientes en el propio sitio web de la BSI. dpa informa de que la BSI subraya que, como Keenadu está en el firmware, no basta con un análisis antivirus ni con restablecer el estado de fábrica. Su lista de precauciones incluye también desconectar la tableta de internet, no introducir en ella contraseñas ni datos bancarios, preguntar al fabricante si hay un firmware nuevo y cambiar, desde otro dispositivo de confianza, las contraseñas de las cuentas usadas en la tableta, en particular la cuenta de Google, el correo electrónico y las cuentas bancarias.

Kaspersky recomienda igualmente buscar una actualización de firmware del fabricante y dejar de usar el dispositivo hasta que se sustituya el firmware. Advierte de que instalar uno mismo el firmware puede dejar el dispositivo inservible.

## Qué se discute o no se sabe

No se encontró ninguna disputa. El anuncio de la BSI no da ninguna cifra de dispositivos infectados en Alemania ni nombra fabricantes o modelos. Kaspersky cree que Keenadu entró en el firmware mediante un ataque a la cadena de suministro, así que es posible que los fabricantes no supieran que sus dispositivos estaban infectados.

## Fuentes

- BSI, [BSI informiert Betroffene über Schadsoftware-Infektionen](https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html) (en alemán), 16 de diciembre de 2026.
- BfDI, [nota breve sobre la medida de la BSI contra Keenadu](https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html) (en alemán).
- BSI, [Keenadu](https://www.bsi.bund.de/DE/Themen/Verbraucherinnen-und-Verbraucher/Cyber-Sicherheitslage/Methoden-der-Cyber-Kriminalitaet/Botnetze/Steckbriefe-aktueller-Botnetze/Steckbriefe/Keenadu/keenadu_node.html), la página de la BSI sobre la botnet Keenadu y su aviso (en alemán), consultada el 21 de diciembre de 2026.
- dpa, a través de teltarif, [Tablet already infected at purchase: BSI warns with red popup](https://www.teltarif.de/en/bsi-keenadu-tablets-schadsoftware-android/news/108621.html) (traducción automática al inglés), 16 de diciembre de 2026.
- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17 de febrero de 2026.
