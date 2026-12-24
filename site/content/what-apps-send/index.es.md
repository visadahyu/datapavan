---
title: "¿Qué envían las apps de mi teléfono, y a quién?"
description: "Cómo ver en Android, sin root, cuánto envía cada app, a dónde se conecta y qué rastreadores lleva, y qué es lo que ninguna herramienta puede decirte."
---

En un teléfono Android normal, sin root, puedes averiguar tres cosas de una app: cuánto envía, a dónde se conecta y
qué rastreadores conocidos hay en su código. Lo que normalmente no puedes ver es el contenido. Casi todo lo que envía
una app está cifrado, y eso también te protege a ti.

Esta página dice cómo ver cada una de las tres, con Android por sí solo, con Datapavan o con otras herramientas, y qué
significan las respuestas. Comprobado el 23 de diciembre de 2026. Si algo de aquí es incorrecto o está desactualizado,
[avísanos](https://github.com/visadahyu/datapavan/issues).

## Cuánto: tu teléfono ya lo cuenta

Android cuenta lo que usa cada app en datos móviles y Wi-Fi. En los ajustes, abre la página de la app y busca su uso
de datos; el nombre exacto depende del fabricante del teléfono. Muestra una sola cantidad, y cuánto de ella fue en
segundo plano, pero no separa lo que se envió de lo que se recibió.

[Datapavan Basic](../) lee ese mismo recuento, una vez que le das acceso a datos de uso, y muestra lo que cada app
**envió** y lo que recibió en los últimos 7 o 30 días. También puede comprobar una sola actividad: lee el recuento, tú
usas la app, y vuelve a leer el recuento.

El recuento tiene una laguna: un archivo que el propio servicio de descargas de Android obtiene para una app, y las
notificaciones que llegan por el servicio push del teléfono, pueden contarse en una app del sistema en lugar de en esa
app.

Una cifra grande no prueba nada. Una copia de seguridad de fotos envía mucho porque tú se lo pediste. Estos casos
merecen una segunda mirada:

- una app que envió mucho mientras tú solo mirabas o deslizabas la pantalla;
- una app que llevas meses sin abrir y que sigue enviando;
- una app cuya función no necesita internet para nada.

## A quién: una VPN que se queda en el teléfono

Android no tiene ninguna pantalla que muestre a dónde se conecta una app. Otra app puede mostrarlo ocupando el espacio
de VPN del teléfono y pasando el tráfico desde el propio teléfono, sin ningún servidor de por medio. Así funciona
Datapavan Advanced, y también TrackerControl, PCAPdroid, NetGuard y RethinkDNS. [Se diferencian en lo que hacen con
él](../compare/).

Entonces ves el nombre o la dirección de cada servidor y cuándo se conectó la app y, en la mayoría de estas
herramientas, cuántos datos pasaron. Tres límites:

- **Una sola VPN a la vez.** Android solo ejecuta una, así que tu VPN habitual queda desactivada mientras tanto, salvo
  que la herramienta pueda pasar tus apps a través de ella.
- **Las apps pueden saber que hay una VPN activa,** y unas pocas se niegan a funcionar.
- **El nombre de un servidor es una pista, no una respuesta.** Muchas empresas alquilan las mismas grandes nubes, y
  una misma empresa puede tener servidores tanto por buenas como por malas razones.

## Qué rastreadores: lo que hay en el código

Muchas apps llevan código de empresas de publicidad y de analítica. Ese código tiene nombres que un analizador puede
reconocer. Datapavan Basic lee el código de las apps de tu teléfono y lo compara con la lista de
[εxodus](https://exodus-privacy.eu.org/) y con una lista propia. El propio εxodus publica
[informes](https://reports.exodus-privacy.eu.org/) sobre muchas apps, así que puedes mirar antes de instalar.

Un rastreador en el código no es un rastreador en acción: puede que nunca se ejecute. Y uno renombrado o cargado más
tarde no se detecta. No encontrar nada no prueba que no haya nada.

## Lo que una herramienta no puede decirte

Ninguna herramienta que no descifre el tráfico puede decir «esta app envió tus contactos». Ve que algo salió, cuánto, cuándo
y a dónde. Datapavan nunca descifra el tráfico. Algunas herramientas pueden hacerlo, con algunas apps, mediante pasos
adicionales que reducen la protección del teléfono mientras duran; eso es trabajo para quienes prueban apps.

Aun así, puedes actuar desde el otro lado: **quítale a una app lo que tiene permitido leer.** Una app a la que nunca
se le permitió usar tus contactos, tu ubicación o tu micrófono no puede leerlos en este teléfono. Eso no lo cubre
todo. Tu dirección IP sigue revelando aproximadamente dónde estás, y quienes tienen tu número pueden compartir sus
contactos con la misma empresa.

## Un ejemplo de nuestro propio teléfono

Un día de noviembre de 2026 examinamos durante unos minutos una versión de la app de un banco, en el teléfono del
propio proyecto. Al abrirse, leyó el portapapeles, donde puede seguir una contraseña o un código copiado. Mientras se
usaba, se conectó al servidor del banco y también a dos servicios de marketing. Las conexiones estaban cifradas, así
que no sabemos qué llevaban. [El hallazgo
completo](https://github.com/visadahyu/datapavan/blob/main/docs/findings/blu-bank-app.md) dice cómo se midió y qué no
se comprobó.

Eso es lo que puede darte una mirada así: no un secreto interceptado al salir, sino una idea de quién recibe algo de la app.

## Por dónde empezar

1. **Quítale a una app lo que no necesita:** el micrófono, la cámara, la ubicación, los contactos. Si después deja de
   funcionar algo que quieres, vuelve a permitir ese acceso en los ajustes.
2. **Elimina las apps que has olvidado.** Aún pueden tener permisos y usar datos.
3. **Mira cuántos datos usaron las demás** en los últimos 30 días, y empieza por la parte de arriba de la lista.
4. **De las pocas que te hagan dudar, mira a dónde se conectan,** durante un día de uso normal.
5. **Luego decide:** quédate con la app, corta sus datos en segundo plano en los ajustes, bloquea sus rastreadores o
   usa su sitio web en su lugar.
