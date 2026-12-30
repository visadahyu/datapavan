---
title: "GreedyRat convierte cajas de TV Android baratas en proxies y en teléfonos virtuales de alquiler"
date: 2026-11-30
categories: ["malware"]
params:
  head: "GreedyRat convierte cajas de TV Android baratas en proxies"
  source: "XLab, Qianxin"
  link: "https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/"
  source2: "Security Affairs"
  link2: "https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html"
  what: "XLab, de Qianxin, informó de una botnet que vende el ancho de banda de cajas de TV Android infectadas a través de una media de 6 a 8 servicios para compartir ancho de banda en cada caja, y ejecuta en ellas teléfonos virtuales de alquiler. Una cuenta de los operadores mostraba más de 450 000 dispositivos activos el 28 de septiembre, casi todos en conexiones domésticas; Brasil tenía la mayor proporción de sus consultas DNS. Entre los modelos infectados están las cajas T95MAX, T95N, MXQ PRO, A95X F3 y HK1 RBOX y el proyector hy320."
  why: "La infección puede venir con el dispositivo: un modelo de caja descargó el malware en una actualización de firmware, y el grupo también vende sus propias cajas."
  disputed: "XLab no ha reproducido la infección por la actualización de firmware y no puede decir si se comprometió el servidor de un fabricante o si un fabricante participó; afirma que los prefijos de dirección MAC que enumera no demuestran que sus titulares estén implicados. Las cifras de dispositivos son estimaciones suyas. Agencias asociadas tomaron el control de un dominio central el 9 de noviembre, pero XLab advierte que los operadores pueden recuperar el control a través de los canales de actualización."
---

## Contexto

Algunos servicios pagan a la gente un pequeño «ingreso pasivo» por compartir su conexión a internet; XLab, el laboratorio de investigación de amenazas de la empresa de seguridad china Qianxin, señala que su negocio es en realidad una red de proxies residenciales, que vende acceso a través de conexiones domésticas corrientes. El proxyjacking es el uso de esos servicios en un dispositivo sin permiso de su dueño. Las cajas de Android TV baratas, que se conectan a un televisor, son un objetivo frecuente de las botnets.

## Qué pasó

El 14 de julio de 2026, XLab capturó un programa sospechoso llamado «daemon12138». Resultó ser un nuevo tipo de botnet para cajas de Android TV, que XLab llamó GreedyRat porque mete en cada dispositivo infectado de seis a ocho kits de compartición de ancho de banda, de los 15 kits distintos que encontró, entre ellos Pawns y Repocket. XLab publicó su informe el 30 de noviembre de 2026.

GreedyRat gana dinero de varias maneras: vende el ancho de banda de las cajas a través de esos servicios, sin que lo sepan sus dueños; vende proxies residenciales y «teléfonos en la nube» directamente a clientes; y hace clic en anuncios. Los teléfonos en la nube son teléfonos Android virtuales que ejecuta dentro de las cajas infectadas, con QEMU o Docker, para actividades como interacción falsa, creación masiva de cuentas y fraude financiero. XLab dice que es la primera vez que se ve una granja de teléfonos en la nube construida sobre un gran número de dispositivos reales comprometidos. Sus muestras también admiten ataques DDoS. El grupo tiene su propia plataforma de venta de cajas Android, anunciada con la frase «nuestras cajas te hacen ganar dinero», que le permite preinstalar el malware.

XLab encontró las primeras muestras de agosto de 2023; un dominio de mando se resuelve desde noviembre de 2022. A través de las estadísticas de las cuentas en los servicios, contó el 28 de septiembre de 2026 más de 450 000 dispositivos infectados activos solo en una cuenta, el 97,9 % de ellos en conexiones residenciales, y recogió más de 660 000 direcciones de red (MAC) de dispositivos. El 9 de noviembre de 2026, según XLab, organismos asociados tomaron el control del dominio principal aibigdatausa, y los operadores perdieron temporalmente el control.

## A quién afecta

Los dueños de cajas de Android TV. XLab confirmó infecciones en las cajas T95MAX, T95N, MXQ PRO, A95X F3 y HK1 RBOX y en el proyector hy320 con firmware TXCZ. En 2025, un usuario de los foros de XDA descubrió que una caja A95X F3 Air descargó automáticamente una actualización de firmware, A95X_F3_AIR_M-9.0.0-202502281521, que contenía el malware. Según las solicitudes DNS, los países con más infecciones fueron Brasil (19,4 %), Sudáfrica, Colombia, Venezuela, Argentina, España, Estados Unidos, Ecuador, Uzbekistán y Chile; Estados Unidos ocupó el primer puesto en ancho de banda usado.

## Qué se puede hacer

XLab sugiere que los dueños de cajas Android comprueben si la dirección MAC de su dispositivo empieza por uno de los cuatro prefijos que encontró en el 83,4 % de los dispositivos infectados: c4:2a:fe, cc:f3:05, 00:1a:79 o 68:1d:ef. Si es así, y la caja se ralentiza a menudo sin motivo claro, aconseja estar alerta y usar los detalles técnicos de su informe para comprobarlo mejor. Security Affairs señala que la infección puede producirse antes de comprar el dispositivo.

## Qué se discute o no se sabe

XLab no ha reproducido la infección a través de la actualización de firmware, así que no puede decir si el servidor de actualizaciones del fabricante fue comprometido o si el propio fabricante gestiona GreedyRat. Subraya que los prefijos de las direcciones MAC no significan que las empresas que los registraron estén implicadas, ya que la fabricación por contrato y la venta con marca blanca son habituales en el sector de estas cajas. La cifra de 450 000 procede de una sola cuenta; XLab, con prudencia, describe la botnet como con más de 100 000 dispositivos activos al día. Advierte de que, aunque se tomó el dominio principal, los operadores pueden enviar nuevas muestras por el canal de actualización de las cajas y recuperar el control, y de que los productos de seguridad habituales detectan mal las muestras de GreedyRat.

## Fuentes

- XLab, Qianxin, [Greedyrat Turns Android TV Boxes Into a Money-Printing Cloud Phone Farm & Proxyjacking Empire](https://blog.xlab.qianxin.com/greedyrat-turns-android-tv-boxes-into-a-money-printing-cloud-phone-farm-proxyjacking-empire/), 30 de noviembre de 2026.
- Security Affairs, [GreedyRat Malware Uses Android TV Boxes for Proxy Fraud and Cloud Phone Farms](https://securityaffairs.com/204483/malware/greedyrat-malware-uses-android-tv-boxes-for-proxy-fraud-and-cloud-phone-farms.html), 2 de diciembre de 2026.
