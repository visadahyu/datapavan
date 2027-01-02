---
title: "Si alguien puede revisar tu teléfono"
description: "Qué guarda y qué no guarda el ajuste «No guardar nada en este teléfono» de Datapavan, qué no puede ocultar y qué puedes hacer antes de que alguien revise tu teléfono."
---

Alguien puede revisar tu teléfono: en una frontera o un puesto de control, o alguien de tu familia, tu pareja o tu empleador.
Datapavan tiene un ajuste para esto, **No guardar nada en este teléfono**. Esta página explica qué guarda y qué no, qué
no puede ocultar ninguna app y qué puedes hacer antes de una revisión.

Describe la versión 0.2.2 de Datapavan Basic y Datapavan Advanced. Si algo de lo que dice es incorrecto o no está claro,
[cuéntanoslo](https://github.com/visadahyu/datapavan/issues).

## La pregunta

La primera vez que abres cualquiera de las dos ediciones, te pregunta:

> ¿Podría otra persona revisar este teléfono? Por ejemplo, en una frontera o un puesto de control, o alguien de tu familia,
> tu pareja o tu empleador.

«Sí» y «No lo tengo claro» activan «No guardar nada en este teléfono»; «No» lo deja desactivado. «No lo tengo claro»
lo activa porque es el error más seguro: dejarlo desactivado por error deja cosas en el teléfono, mientras
que activarlo por error solo te quita algunas comodidades. Antes de que respondas, la pantalla explica qué cambia el
ajuste, qué te cuesta y qué no puede ocultar. Puedes cambiarlo en cualquier momento en Ajustes. Datapavan nunca lee tu
ubicación, tu tarjeta SIM ni tu idioma para adivinar la respuesta, y nada de esto nombra ningún país.

Datapavan Basic no comprueba nada hasta que respondes, para no guardar nada antes de que hayas elegido. Datapavan Basic
y Datapavan Advanced tienen cada uno su propio interruptor: si tienes los dos, responde en cada uno.

## Qué guarda y qué no

El objetivo es que no se encuentre nada útil en Datapavan, no que no se encuentre nada. Las comprobaciones de
Datapavan se pueden volver a hacer desde el teléfono en cualquier momento, así que, con este ajuste activado, no guarda
ningún historial de lo que hiciste tú ni de lo que hicieron otras apps.

**En las dos ediciones**, con el ajuste activado:

- El historial del plan, la revisión de sensores y los resultados de la última comprobación de tus apps se guardan
  solo en la memoria. Desaparecen cuando se apaga la pantalla o la app se detiene. Salir de Datapavan para cambiar algo
  en los ajustes de Android los conserva, así que puedes deshacer un cambio hasta que se apague la pantalla.
- Cuando se apaga la pantalla, las pantallas de Datapavan se cierran y no vuelve nada de una app que hayas mirado.
- Desde Android 14, puede que Android avise solo más tarde a una app en segundo plano de que se apagó la pantalla.
  Entonces las dos cosas anteriores ocurren cuando vuelves a abrir Datapavan o cuando Android lo cierra, lo que puede
  ser horas después.
- Datapavan desaparece de la lista de apps recientes en cuanto sales de él.
- En Datapavan Basic, los teléfonos que le dejas recordar de una comprobación con un segundo teléfono se guardan solo
  en la memoria, y desaparecen en el mismo momento que el historial del plan. Activar el ajuste borra los que
  recordaba antes.
- Se pide a los teclados que no aprendan de lo que escribes en Datapavan. Algunos teclados no lo respetan.
- Un valor que copias, como una huella digital o una contraseña, se marca como confidencial, para que la vista previa
  del portapapeles no lo muestre (Android 13 y posteriores).
- Ningún otro teléfono puede reconocer este en una comprobación posterior con un segundo teléfono. Quien comprueba
  este teléfono recibe una respuesta solo para esa vez. Si antes dejaste que un teléfono reconociera este, activar
  este ajuste le pone fin, y en su próxima comprobación ese teléfono dice que no reconoce este. La página con los
  dígitos se ve igual con este ajuste activado o desactivado. Pero si alguien quiere que toques «Dejar que ese
  teléfono reconozca este», la página siguiente dice que este teléfono no puede hacerlo. Así que alguien que insista,
  o que haga comprobaciones a menudo, puede adivinar que el ajuste está activado.

**En Datapavan Advanced**, además:

- El registro de conexiones no guarda nada, sea cual sea lo que elegiste antes, y «Registrar adónde se conectan las
  apps a través de tu herramienta, WireGuard o un proxy» está desactivado.
- Now, la pantalla de lo que hacen las apps, muestra solo lo que ocurrió desde la última vez que se encendió la
  pantalla, y solo después de que introduzcas el código propio de Datapavan Advanced. Un teléfono entregado después de
  bloquearse no muestra nada de antes.
- El lugar donde se encontró tu herramienta para eludir bloqueos se vuelve a averiguar en cada inicio, así que una
  herramienta que desinstalaste no deja rastro.
- Si eliges ver más de una app o de una herramienta en Now, esa elección dura hasta que se apaga la pantalla, y no se
  registra nada de ella.
- La notificación de resumen está desactivada. Entonces Datapavan Advanced solo muestra una notificación para avisarte
  de algo sobre su VPN, como apps retenidas hasta que desbloquees el teléfono: no nombra ninguna app ni herramienta, y
  la pantalla de bloqueo solo muestra su título. El botón de Ajustes rápidos solo muestra si está activado o
  desactivado.
- La página «Los últimos siete días» y la carta al desarrollador de una app no están, porque las dos se hacen a partir
  de lo que se registró.
- Si elegiste qué pueden hacer las apps recién instaladas, la lista con la que Datapavan distingue una app nueva se
  guarda solo en la memoria. Una app que instales mientras la VPN de Datapavan Advanced está desactivada cuenta
  después como una que ya estaba antes, y tu elección para las apps nuevas no se le aplica.

**Lo que guarda**, porque no puede funcionar sin ello:

- el propio interruptor, tus ajustes de apariencia e idioma, y los paquetes de datos, que son listas públicas;
- en Datapavan Advanced: las apps que envías a través de tu herramienta para eludir bloqueos y la contraseña que
  Datapavan creó para ella, las apps que dejas fuera de la VPN de Datapavan, los ajustes del bloqueo de rastreadores y
  los rastreadores que permitiste, las apps a las que diste menos internet y lo que elegiste para las nuevas, tus
  ajustes de DNS, y la elección de enviar apps a través del propio proxy de una red. Solo los ves después de
  introducir el código de Datapavan Advanced, y «Borrar todo ahora» los borra. Se guardan en un solo archivo, cifrado
  con una clave que guarda el almacén de claves de Android, así que una copia de los archivos del teléfono no muestra
  nada de ellos, salvo que quien la hizo pueda ejecutar código como Datapavan Advanced en ese teléfono;
- en Datapavan Advanced, tus configuraciones de WireGuard, cifradas con una clave, guardada en el hardware seguro del
  teléfono, que solo se abre mientras el teléfono está desbloqueado. Si Datapavan vuelve a iniciarse mientras el
  teléfono está bloqueado, las apps que pasan por ellas esperan hasta que lo desbloquees.
- en Datapavan Advanced, algunos datos sobre su propia VPN, como cuántas veces seguidas volvió por sí sola y, en Android
  10, cuántas veces se le preguntó a Android a qué app pertenece una conexión. No nombran ninguna app, pero muestran
  cuándo funcionó la VPN por última vez.

## Lo que no puede ocultar

- **Que Datapavan está instalado.** Sin root, ninguna app puede ocultarse. La lista de apps de Android muestra
  Datapavan. Los propios registros de Android pueden mostrar que lo usaste: el tiempo de pantalla, el uso de batería y
  de datos, y las apps abiertas recientemente.
- **Que Datapavan Advanced es una VPN.** Mientras funciona, Android muestra su icono de llave. Una vez que le has
  permitido configurar su VPN, los ajustes de VPN de Android la nombran, incluso mientras está desactivada.
- **Que este ajuste está activado.** Cualquiera que tenga tu teléfono desbloqueado puede abrir los ajustes de
  Datapavan y verlo.
- **Adónde se conecta tu herramienta para eludir bloqueos.** Mientras funciona, Now muestra adónde se conecta hasta
  que se apaga la pantalla, durante diez minutos después de que termine cada conexión: sus servidores, puentes y
  relés, y los sitios a los que llega directamente por las apps que envías a través de ella. Esto está protegido por
  el código propio de Datapavan Advanced. Quien consiga el código los ve, y podría hacer que se bloquee un puente o un
  servidor para todas las personas que lo usan.
- **Que Datapavan Basic usó la cámara.** Si compruebas otro teléfono y dejas que Datapavan Basic lea sus códigos con
  la cámara, Android lo anota y, desde Android 12, lo muestra en sus ajustes durante un tiempo.

También tiene un pequeño coste: solo puedes deshacer un cambio hasta que se apaga la pantalla, cada comprobación de tus
apps vuelve a leer todas las apps, y Datapavan Advanced te pide su código cada vez que vuelves a él. En un teléfono de
gama media de 2019 con unas 400 apps, contando las del propio Android, cada comprobación tardó unos 15 segundos, y hasta unos 20 segundos en los primeros inicios después de una instalación o una actualización.
Con más apps tarda más.

Datapavan no ofrece un icono ni un nombre disfrazados. Solo cambiarían la pantalla de inicio: los ajustes de Android,
las pantallas de batería y de uso de datos, las notificaciones y, en Datapavan Advanced, la VPN seguirían mostrando el
nombre real, y un disfraz descubierto puede parecer peor que una app de seguridad corriente a la vista de todos.

## El código propio de Datapavan Advanced

Con «No guardar nada en este teléfono», Datapavan Advanced tiene un código propio, que el código de desbloqueo de tu
teléfono no abre, para que un teléfono desbloqueado bajo presión no lo abra también. Tiene al menos 6 dígitos o
letras, y nunca se guarda. Se bloquea cuando se apaga la pantalla y en cuanto sales de sus pantallas. Después de cinco
códigos incorrectos, cada nuevo intento tiene que esperar más; no se borra nada después de códigos incorrectos.
Deliberadamente, no es una huella dactilar ni un rostro: es más fácil obligar a alguien a usarlos que a dar un código. Si lo olvidas,
«Olvidé el código» solo ofrece borrar lo que protege.

### Añadir una configuración de WireGuard desde un archivo

Para elegir un archivo, una imagen o una foto, sales de Datapavan a una pantalla de Android. Datapavan Advanced se
bloquea cuando sales, y pide su código antes de mostrar lo que elegiste.

- **Mientras eliges, la lista de apps recientes puede mostrar Datapavan,** con los nombres de tus archivos o la imagen
  del código que ve la cámara. Si sales de la pantalla de Android con el botón de inicio, queda abierta detrás hasta
  que se apague la pantalla del teléfono.
- **El selector de imágenes de Android puede tapar solo una parte de la página de Datapavan.** Entonces Datapavan no
  se bloquea: sigue abierto debajo del selector y no pide ningún código. No entregues el teléfono en ese momento.
- **En dos casos, la pantalla de Android puede seguir abierta después de que el teléfono se bloqueara y se
  desbloqueara de nuevo:** en Android 14 y posteriores con la VPN de Datapavan desactivada, sobre todo si entretanto
  fuiste a otra app; y cuando Android cerró Datapavan para liberar memoria. Entonces, quien tenga en la mano el
  teléfono desbloqueado puede ver que estabas eligiendo un archivo, y los nombres de tus archivos. Datapavan en sí
  sigue bloqueado. Vuelve atrás desde la pantalla de Android antes de dejar el teléfono.
- **El archivo en sí se queda donde lo guardó tu navegador, y contiene la clave privada.** También la contiene una
  imagen del código. Una vez que el servidor de la configuración haya respondido por primera vez, y mientras sigas en
  la página, Datapavan puede ofrecerte borrar el archivo, si está en el almacenamiento del propio teléfono. Con este
  ajuste activado, ese ofrecimiento aparece rara vez, porque salir de la página le pone fin. En ese caso, borra tú el
  archivo o la imagen. Una segunda descarga, una copia de seguridad o una copia en una nube se queda.

## Desinstalar antes de una revisión

Para no dejar ningún rastro de Datapavan, elimínalo antes de que revisen el teléfono y vuelve a instalarlo después
desde una fuente de confianza. Un archivo APK que quede en tus descargas también se encontraría.

- Eliminar Datapavan Basic también borra sus ajustes. Con «No guardar nada en este teléfono» desactivado, también borra
  el historial del plan y la revisión de sensores.
- Eliminar Datapavan Advanced también borra su código propio y tus configuraciones de WireGuard. Olvida qué apps pasan
  por tu herramienta y qué rastreadores permitiste. Tendrías que volver a configurarlo todo.
- Google Play conserva Datapavan Basic en la lista de apps de tu cuenta de Google incluso después de que lo elimines.

## El espacio privado de Android

En Android 15 y posteriores, donde el fabricante de tu teléfono lo ofrece, el espacio privado de Android oculta las
apps instaladas en él de la pantalla de inicio, las apps recientes, las notificaciones y Ajustes mientras está
bloqueado ([documentación de Android](https://source.android.com/docs/security/features/private-space)). Aun así,
alguien puede pedirte que lo abras.

- Datapavan Basic puede ir ahí, pero entonces solo comprueba las apps que hay dentro del espacio, no las demás de tu
  teléfono.
- Datapavan Advanced no es adecuado para él: las apps del espacio se detienen mientras está bloqueado, y una VPN solo
  cubre las apps de su propio espacio.

## Una app de pánico y «Borrar todo ahora»

Con «No guardar nada en este teléfono» activado, **«Borrar todo ahora»** está en el menú principal de cada edición y en
la pantalla de bloqueo de Datapavan Advanced: un toque y una confirmación. Borra todo lo que guarda Datapavan excepto el
interruptor, tus ajustes de apariencia e idioma, los paquetes de datos, el código propio de Datapavan Advanced y la app
de pánico que conectaste, para que quien tenga el teléfono después no pueda poner un código nuevo y mirar Now. También
borra tus configuraciones de WireGuard y las claves que las abrían. Las apps que envías a través de tu herramienta o de
una configuración de WireGuard siguen yendo por ese camino hasta que se detiene la VPN de Datapavan Advanced, para que
ninguna salga directamente mientras tanto.
Lo que hace falta para ello, como la contraseña de tu herramienta, queda en memoria hasta que la VPN se detenga:
desactiva la VPN para borrarlo también. Después vuelves a elegir las apps.
Si Android vuelve a iniciar la VPN por sí
mismo antes que tú, como hace una VPN siempre activada después de reiniciar el teléfono, retiene todas las apps, para
que ninguna salga directamente, hasta que vuelvas a completar la configuración de Datapavan Advanced: su primera línea
lo dice en cuanto escribes su código.

Las dos ediciones también responden a una **app de pánico**, como
[Ripple](https://guardianproject.info/code/panickit/), que puede enviar una señal desde un botón o un acceso directo.
La conectas tú, desde la app de pánico, y lo confirmas en Datapavan; nada la conecta por ti. Solo la app que
conectaste, comprobada por su nombre de paquete y su certificado de firma, puede hacer que Datapavan lo borre todo. Si
«No guardar nada en este teléfono» está desactivado y elegiste que la señal lo borre todo, también borra las claves
con las que otros teléfonos reconocen este y, en Datapavan Basic, los teléfonos que recuerda. Entonces, en su próxima
comprobación, un teléfono que podía reconocer este dice que no lo reconoce. Datapavan Basic y Datapavan Advanced
borran cada uno solo lo suyo. Una señal de cualquier otra app solo bloquea Datapavan Advanced, y no hace nada en
Basic. Conectar una app de pánico siempre pide antes el código de Datapavan Advanced, si hay uno configurado.

## Borrar delante de alguien

Datapavan no tiene un segundo código que lo borre todo, ni un código señuelo que abra una app vacía, ni borrado después
de códigos incorrectos. Con este ajuste activado queda poco que borrar en el momento de una revisión, y un borrado, si
lo quieres, puede hacerse antes.

Algunos sistemas ofrecen un código así para todo el teléfono: GrapheneOS tiene un PIN de coacción que borra el teléfono
al introducirlo ([GrapheneOS](https://grapheneos.org/features)). Borrar un teléfono delante de quien lo revisa puede
dar lugar, en sí mismo, a una acusación: en 2025, a un viajero cuyo teléfono, según se dijo, se había borrado de esta forma
durante una revisión en la frontera se le acusó en virtud de una ley contra la destrucción de bienes para impedir su
incautación, y se declaró no culpable
([Freedom of the Press Foundation](https://freedom.press/digisec/blog/protester-targeted-by-doj-over-phone-wiping-duress-passcode/)).
Datapavan no lo recomienda ni lo desaconseja; la decisión es tuya.
