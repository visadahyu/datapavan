---
title: "Política de privacidad"
---

Esta es una traducción. El [texto en inglés](https://datapavan.org/privacy/) es el que se aplica.

- **Vigente desde:** 2026-11-07
- **Actualización:** 2026-12-09, con las líneas de Datapavan Advanced para la 0.2.0, lo que la auditoría lee sobre la
  identidad del teléfono (ADR 0056), la pregunta que ambas ediciones hacen primero (ADR 0047), las señales sobre la
  propia copia de Datapavan, con las capturas y grabaciones de pantalla de las que Android le avisa (ADR 0040), y las
  notificaciones y los permisos de red de Advanced; y 2026-12-15, con lo que la 0.3.0 trae a ambas ediciones (ADR 0060,
  0061 y 0062): el registro de sensores, el permiso por USB, los recuentos por tipo de destino, la línea base y sus
  marcas, y los comprobantes del registro de transparencia; y 2026-12-19, con el último uso del portapapeles de cada app, tal
  como lo registra Android, mediante el mismo permiso (ADR 0060); y 2026-12-21, con lo que el registro de sensores
  cuenta como llamada: solo las llamadas propias de tu teléfono (ADR 0060); y 2026-12-22, con lo que significa la hora
  de un último uso, cuándo nombra Datapavan Advanced la app que usó el micrófono o una cámara, y lo que el permiso
  concedido por USB puede abrir a una app hecha para ello; Datapavan no lo es (ADR 0060); y 2026-12-23, con el número de
  la versión que trae lo que abajo está marcado «desde la 0.3.0», llamada aquí 0.2.2 hasta ese día: la 0.2.2 es ahora
  una actualización más pequeña que llega primero y no tiene nada de eso; y el mismo día, con los números que contiene
  la línea base de cada app (ADR 0061), con lo que el registro de sensores guarda de un día con llamadas, y con que el
  registro de conexiones puede mostrar lo que tu app de teléfono y los servicios de Google Play envían en torno a una
  llamada (ADR 0060); y 2026-12-24, con lo que la 0.2.2 cambia en Datapavan Advanced: cuándo se obtiene la clave de un
  servidor DNS, qué nombres pueden no ir por las vías cifradas, qué dice el resumen de los datos enviados sin nombre de
  app, qué parte de ellos pasa por tu configuración de WireGuard predeterminada, qué cambia en Android 10, qué queda en
  memoria después de «Borrar todo ahora», y sus nuevos avisos; y, en ambas ediciones, qué se pregunta sobre la SIM del
  teléfono; y 2026-12-25, con lo que la entrada de un día en el registro de sensores dice de las apps que hay en ella y
  lo que las notificaciones pueden decir del uso del micrófono y las cámaras, cada una solo si la activas (ADR 0060),
  con la consulta que el propio Datapavan Advanced hace a un servidor DNS que tarda en responder, y con lo que guarda en
  memoria de las conexiones que las apps mantienen abiertas; y 2026-12-26, con el interruptor «Only Oblivious DoH», que
  la 0.3.0 trae a Datapavan Advanced, con lo que esa versión lee del recuento propio de Android del tráfico fuera de la
  VPN de Datapavan, y con cuánto tiempo conserva «Now» el registro de sensores (ADR 0060); y el mismo día, con lo que
  Datapavan Advanced guarda del registro de Android del último uso, con qué exactitud da la hora la página de una app, y
  el sí que Datapavan pide antes de leer nada de él (ADR 0060); y 2026-12-27, con los recuentos que la 0.3.0 hace de
  cómo envía una app, y lo que contiene el registro de conexiones para que se puedan comparar los días de una app (ADR
  0037 y 0061); y 2026-12-28, con lo que pasa con el correo que escribes al proyecto
- **Responsable:** el mantenedor de Datapavan (mehdashti), hasta que se constituya la Fundación Visadahyu

**Datapavan no recopila ningún dato sobre ti.**

## Qué significa esto en la práctica

- **Sin analítica, sin informes de errores, sin telemetría.** La app no contiene SDK de terceros que puedan enviar datos.
- **Sin cuentas.** Nunca te registras ni nos das nada, salvo que decidas escribirnos ([Contacto](#contacto)).
- **Sin servidores que reciban datos de usuarios.** La app no se conecta a ninguno. Si nos escribes, nuestro servidor de correo tiene tu correo ([Contacto](#contacto)). El sitio web del proyecto, datapavan.org, es estático y no guarda ningún registro de accesos. Tampoco guarda registro de las descargas que ofrece. Las descargas desde GitHub y las tiendas de apps se rigen por sus propias políticas.
- **Todo se queda en tu teléfono.** Todo el análisis se hace en el dispositivo. Los datos propios de Datapavan se guardan en el almacenamiento privado de la app.
- **Ninguna copia de seguridad sale del teléfono.** La copia de seguridad en la nube de Android y la transferencia entre dispositivos están desactivadas para los datos de Datapavan.
- **Al desinstalar se borran los datos de Datapavan.**

## Qué guarda Datapavan en tu teléfono

- **El registro del plan de corrección.** Por cada cambio que haces con el plan: el nombre de paquete
  de la app, la hora, la pantalla que abrió y lo que la app tenía antes y después (sus permisos
  sensibles, su acceso especial y su permiso de VPN, y si estaba habilitada e instalada). Te permite
  deshacer un cambio y ver si alguno ha vuelto. La pantalla del registro lo borra con un toque.
- **La revisión estricta de sensores:** qué acceso tenía cada app cuando la revisaste.
- **Tus ajustes:** la apariencia y, antes de Android 13, el idioma que elegiste.
- **Los resultados del análisis de rastreadores,** para no volver a analizar las apps que no han
  cambiado, y los **paquetes de datos** que importaste.
- **Señales sobre la propia copia de Datapavan, solo en memoria** (desde la 0.2.0): lo que cada uno de sus procesos lee
  de sí mismo para saber si hay un depurador, otra app que ejecuta Datapavan dentro de sí misma o una herramienta que
  cambia cómo se ejecutan las apps, y cuántas capturas de sus pantallas le dijo Android que se hicieron desde que se
  inició. Se muestran en la página «¿Es auténtica esta copia?», nunca se guardan en el disco y nunca se envían.

- **Los comprobantes del registro de transparencia que importaste** (desde la 0.3.0): cada uno dice que un archivo que
  Datapavan publicó, como una de sus apps o un paquete de datos, está en un registro público de sus versiones. Datapavan
  lee su propia app instalada y la de la otra edición, donde esté instalada, para compararlas con los comprobantes, y no
  guarda ningún resultado; un comprobante solo dice qué versión está instalada, algo que el teléfono muestra de todos modos,
  así que se guarda también con «No guardar nada en este teléfono», como los paquetes de datos.

Todo ello se queda en el almacenamiento privado de la app y nunca se incluye en copias de seguridad ni
se envía. Cualquiera que pueda abrir Datapavan en tu teléfono desbloqueado puede verlo, igual que puede
ver el resto de la app.

**«No guardar nada en este teléfono»** (en los ajustes de cada edición). Cada edición pregunta primero si otra persona
podría revisar este teléfono, sobre tu situación y nunca sobre dónde estás: «Sí» y «No lo tengo claro» lo activan,
«No» lo deja desactivado. No se lee nada del teléfono, como su ubicación, su SIM o su idioma, para adivinar la
respuesta. Datapavan Basic no comprueba nada antes de que respondas, para no guardar nada antes de que hayas elegido;
hasta que respondas, Datapavan Advanced actúa como si estuviera activado. Con él activado, el registro del plan, la
revisión de sensores y los resultados del análisis se guardan solo en memoria, y desaparecen cuando se apaga la
pantalla o la app se detiene (desde Android 14, si Datapavan está en segundo plano, quizá solo cuando vuelvas a
abrirlo o Android lo cierre, lo que puede ser horas después); en Advanced, el registro de conexiones no guarda nada,
el lugar donde se encontró tu herramienta se vuelve a buscar en cada inicio, y las apps y herramientas que elegiste
ver una por una se guardan solo en memoria, hasta que se apaga la pantalla. Al activarlo se borra lo que no habría
guardado. Guarda un pequeño archivo propio que indica si está activado, que también puede ver cualquiera que abra los
ajustes. Con él activado, «Borrar todo ahora» borra todo lo que guarda Datapavan excepto ese interruptor, tus ajustes
de apariencia e idioma, los paquetes de datos, los comprobantes que importaste y la app de pánico que conectaste, en ambas
ediciones; en Advanced también conserva el código propio de Advanced. Mientras la VPN de Advanced está activa, lo que
necesita para seguir como antes queda en memoria hasta que la VPN se detenga, para que entretanto ninguna app salga
directamente: desactiva la VPN para borrar también eso. Incluye qué apps pasan por tu herramienta o por una
configuración de WireGuard y cuáles dejaste fuera, tu herramienta con su contraseña, el servidor DNS y los proxies que
elegiste, y los ajustes del bloqueo de rastreadores con los resultados del análisis. Android guarda una copia de ello en
su propia memoria, por si termina el proceso de Datapavan; en la copia no hay ninguna configuración de WireGuard. Nada
de ello se escribe en el almacenamiento.

**Una app de pánico que conectes,** como Ripple: Datapavan guarda su nombre de paquete, la huella digital de su
certificado de firma y lo que debe hacer su señal, para distinguirla de cualquier otra app. La parte de Datapavan que
recibe las señales de pánico es una de las partes, además del icono de la app, que otras apps pueden iniciar; no lee
nada de lo que envían salvo la propia señal. Otra, solo en Datapavan Advanced, es la que abre una pulsación larga en
sus botones de Ajustes rápidos: no lee nada de lo que se le envía, y abre «Now» solo después de que se desbloquee el
teléfono, tras el código propio de Advanced si hay uno configurado. Los propios botones solo los puede iniciar Ajustes
rápidos de Android. Desde la 0.3.0, una vez que respondiste «No» a la pregunta de arriba, otras apps también pueden
iniciar la parte de Datapavan Advanced que dibuja su widget de la pantalla de inicio: se le envíe lo que se le envíe,
solo vuelve a dibujar el widget.

**Lo que la auditoría lee sobre el teléfono, y no guarda en ningún sitio.** Cada auditoría pide al hardware seguro del
teléfono una declaración firmada del estado del bootloader y del parche de seguridad y, desde Android 12 en los
teléfonos que la ofrecen, del fabricante y el modelo con los que se configuró el teléfono en fábrica. Compara estos
datos con lo que declara el sistema y, cuando el hardware indica que el bootloader está desbloqueado o que el sistema
no está verificado, la compilación de la parte del sistema con la de la parte del proveedor, y lee si las opciones
para desarrolladores y la depuración están activadas. Cuando abres la lista de apps que instaló el software del
teléfono, Datapavan pregunta a Android, sin ningún permiso, si se puede leer la SIM predeterminada del teléfono, el
nombre, los códigos y el país de su operador, si esta da a Datapavan privilegios especiales (carrier privileges), y si
el modo avión está activado. Nunca pide tu número de teléfono ni los números propios de la SIM. Datapavan nunca pide a
Android el IMEI ni el número de serie del teléfono, que Android no le da. La declaración del hardware puede llevar un
número del propio hardware seguro; Datapavan lo comprueba y no guarda nada de él. Desde la 0.3.0, mientras Datapavan
Basic está abierto, Android también le dice si el micrófono o una cámara está en uso, pero no por qué app; el resumen
general lo muestra mientras sea así. Nada de esto se guarda ni se envía: cada auditoría lo vuelve a leer, y la SIM se
lee de nuevo cada vez que esa lista la muestra.

**El registro de Android del último uso que cada app hizo del micrófono y las cámaras, y del portapapeles** (desde la
0.3.0, solo si lo concedes): si concedes a Datapavan el permiso `GET_APP_OPS_STATS` una vez por USB desde una
computadora, con su guía, y luego dices que sí en la app, la página de cada app muestra cuándo usó esa app por última
vez el micrófono o una cámara, tal como lo registró Android (desde Android 11, cuándo empezó ese uso; en Android 10,
cuándo terminó): la hora durante 24 horas, y después solo el día (en Datapavan Advanced en Android 10 y 11, para el
micrófono y las cámaras, solo el día desde el principio). De las propias apps de llamadas del teléfono no
muestra ninguno, porque su último uso es tu última llamada. La página de otra app que graba llamadas telefónicas sí puede mostrar cuándo fue tu última llamada. La página muestra también cuándo registró Android por
última vez que esa app leyó el portapapeles (en Android 10, que lo pidió, aunque se lo rechazara) o fue avisada de que
había cambiado: solo la hora, nunca lo que contenía, que Datapavan nunca lee. De lo que muestra la página de una app,
Datapavan no guarda nada: Android guarda ese registro, y Datapavan lo lee cuando lo muestra, un tipo de uso cada vez,
solo el del micrófono, el de las cámaras y el del portapapeles. Datapavan Advanced también lee el registro cuando su
registro de sensores ve que se usa el micrófono o una cámara, y guarda con ese uso la app o las apps que deja como
posibles, durante 24 horas en memoria; y en tu registro de conexiones, si llevas uno, solo la app, cuando descarta
todas las demás. Datapavan no lee nada del registro de Android antes de tu sí, y puedes detenerlo en la app en
cualquier momento; los nombres que tenga hasta entonces se quedan con sus usos. Lo que guarda para esto es tu
respuesta, y si alguna vez tuvo el permiso. Con «No guardar nada en este teléfono», la página de una app muestra solo
lo que las propias pantallas de privacidad de Android muestran a cualquiera que desbloquee el teléfono: las últimas 24
horas en Android 12 y posteriores, nada en 10 y 11, y nada del portapapeles, de cuya lectura las pantallas de Android
no muestran ningún registro. Datapavan Basic de Google Play no pide el permiso.

**Datapavan Advanced, desde la 0.2.0, también guarda:**

- **Un registro de conexiones, solo si eliges llevar uno.** Eliges entre ninguno, 1, 7 o 30 días; hasta que elijas, no
  guarda nada. Cada entrada contiene la app, adónde se conectó (la dirección, el puerto y el nombre, con el origen del
  que Datapavan obtuvo el nombre), los bytes en cada sentido, la hora y si estabas usando la app en ese momento, si se
  ejecutaba con su notificación o ninguna de las dos cosas. Cada entrada se cifra con una clave propia de su día,
  protegida por el almacén de claves de Android; en un teléfono con bloqueo de pantalla, los días anteriores solo se
  pueden leer mientras está desbloqueado. Los días que superan el plazo que elegiste se borran junto con sus claves, y un
  toque lo borra todo. Para las apps que envías a través de tu herramienta para eludir bloqueos, el registro no guarda
  ningún destino salvo que lo actives. Para las conexiones de una herramienta para eludir bloqueos, como las que van a
  sus servidores o puentes, guarda la hora, los bytes y la app, y adónde se conectó la herramienta solo mientras está
  activado «Registrar adónde se conectan las apps a través de tu herramienta, WireGuard o un proxy», o para una
  herramienta que elegiste registrar. Entonces, adónde se conecta la herramienta por su cuenta se registra desde ese
  momento, hasta que lo desactives, pero no adónde se conecta para las apps que envías a través de ella, en la medida en
  que Datapavan puede distinguirlo: una conexión a una dirección que Datapavan pidió a la herramienta, o a un nombre que
  las búsquedas de Datapavan o la propia conexión dieron para lo que pidió, en los diez segundos siguientes a pedirlo. Lo
  que no puede distinguir se registra como propio de la herramienta: una conexión que no nombra nada que Datapavan pueda
  leer, una que se abre después de ese plazo, y lo que envía a través de ella una app que usa el proxy de la herramienta
  en el teléfono, que Datapavan no puede ver. Una conexión de una herramienta cuyos nombres coinciden con un rastreador
  conocido se guarda completa. Aquí cuenta como herramienta una que Datapavan conoce por su clave de firma y que puede
  funcionar junto a la VPN de Datapavan (en su modo proxy, o Tor Browser y Briar, que llevan Tor dentro), y también la
  herramienta a través de la que envías apps. Mientras Datapavan no cuente como herramienta una que elegiste, tu
  elección queda en espera, y sus conexiones se guardan como las de cualquier app. Cuando una app usa un proxy propio, la
  entrada guarda de forma predeterminada que la app usó un proxy, de qué tipo, cuándo, los datos que no nombran ninguna
  dirección (como si se envió una contraseña sin cifrar, si es el proxy de los ajustes de Android, si está en tu red
  local y si Datapavan no pudo determinar que era el proxy de una app de mensajería) y con qué rastreadores conocidos
  coincidieron los nombres de su conexión (por sus identificadores de εxodus, que nombran a la empresa de un rastreador,
  no un destino). Solo mientras está activado «Registrar adónde se conectan las apps a través de tu herramienta,
  WireGuard o un proxy», o para una app cuyo proxy elegiste registrar, guarda también dónde está el proxy (su dirección y
  el nombre que le dio una respuesta DNS), lo que la app le pidió y, para el proxy de una app de mensajería, el nombre
  que envió su conexión en lugar de su destino. Si eliges registrar adónde se conecta una app a través de un proxy, la
  dirección de su proxy y adónde pidió ir se registran como cualquier conexión desde ese momento, hasta que lo
  desactives, pero no para el proxy de los ajustes de Android, un proxy en tu red local, el proxy PAC de Android ni una
  herramienta para eludir bloqueos que aquí cuente como tal. Un proxy que nombra un archivo PAC, o el de los ajustes de
  Android cuando se indica por nombre, puede tomarse por el propio de la app y registrarse. Lo que se registró antes se
  conserva durante los días que elegiste. Nunca guarda la contraseña de un proxy, que Datapavan se salta al leer y no
  almacena, y solo indica que se envió una sin cifrar. Las entradas de una conexión que se tomó por el proxy de una app
  de mensajería esperan diez minutos en memoria antes de escribirse, para que una que Datapavan corrija en ese tiempo se
  escriba correcta. Una solicitud que una app envía al proxy de los ajustes de Android, escrita como para un proxy, se
  guarda como el proxy propio de una app: su tipo y los datos, no la dirección del proxy, mientras ese interruptor está
  desactivado. Lo mismo ocurre con el UDP de una app hacia el retransmisor de su propio proxy SOCKS5 en la dirección del
  propio proxy, mientras está abierta la conexión en la que el proxy aceptó el `UDP
  ASSOCIATE` de la app, para hasta 16 de esas conexiones de una app a la vez; un retransmisor en otra dirección conserva su dirección. Cuando el bloqueo de rastreadores rechazó una
  conexión, su entrada lo indica, con el nombre del paquete de software del rastreador
  (por ejemplo `com.google.firebase:firebase-analytics`), que nombra un rastreador, nunca un destino, y
  se guarda diga lo que diga el interruptor de tu herramienta. Una conexión que Datapavan hizo a través del proxy propio
  de tu red (consulta «A qué se conecta Datapavan Advanced») se guarda como cualquier conexión directa, con adónde se
  conectó y su nombre, y marcada como hecha a través de ese proxy. Su entrada nunca guarda la dirección del proxy, su
  respuesta ni por qué se usó el proxy.
- **El tráfico reciente de cada app, para la vista «Now»,** solo en memoria. Desaparece cuando el firewall se detiene.
  Dónde está el proxy propio de una app (su dirección, su nombre y su red y, para el proxy de una app de mensajería,
  el nombre que envió su conexión) se muestra allí, solo en memoria, mientras la conexión está abierta y durante los
  diez minutos posteriores a que termine, diga lo que diga «Registrar adónde se conectan las apps a través de tu
  herramienta, WireGuard o un proxy». Lo mismo ocurre con adónde se conecta una herramienta para eludir bloqueos, por
  su cuenta o para las apps que la usan, entre ellas las que envías a través de ella: sus servidores, sus puentes y
  los lugares a los que llega directamente para esas apps. Cualquiera que abra «Now» en ese tiempo puede verlos.
  Adónde pidió la app al proxy que fuera se muestra solo mientras ese interruptor está activado, o para una app que
  elegiste registrar así. «Now» también muestra el proxy configurado en los propios ajustes de Android, mientras haya
  uno configurado, y si Datapavan envía apps a través del proxy propio de tu red. Lo que Datapavan averigua de ese
  proxy, como si ahora va primero o si pidió una contraseña, se queda solo en memoria. Para distinguir las conexiones
  propias de Telegram, WhatsApp y Signal de las de sus proxies, también anota en memoria, hasta que el firewall se
  detiene (y a través de los propios reinicios del túnel, que se lo traspasan): cuándo se conectó cada una por última
  vez a la red de su desarrollador, lo que cuenta durante diez minutos; los nombres que Telegram y WhatsApp buscaron a
  través de Datapavan, como hashes que no se pueden revertir, cada uno durante una hora; y cuándo llegó Signal por
  última vez al servidor de un pago o de un registro de depuración, lo que cuenta durante diez minutos. Nada de ello
  se escribe en ningún sitio. Con el bloqueo de rastreadores activado, también cuenta en memoria cuántas búsquedas y
  conexiones detuvo el bloqueo para cada app y rastreador, y desde cuándo. Desde la 0.2.2, «Now» también guarda en
  memoria cuándo estuvieron las apps sin la VPN, durante cuánto tiempo y por qué. Desde la 0.3.0 también pregunta a
  Android cuánto envió y recibió cada app por Wi-Fi y datos móviles, cuando la VPN se inicia o se detiene, cuando
  cambias qué apps dejas fuera, y una vez por minuto mientras «Now» está abierto y hay una app fuera. Lo compara con
  lo que la VPN transportó para cada app, y así «Now» puede decir cuánto envió y recibió cada app que dejaste fuera
  mientras la VPN funcionaba, y cuánto, como mínimo, todas las demás apps juntas en un tiempo sin la VPN, sin nombrar
  ninguna. Esas sumas, y lo que Android respondió para ellas, están solo en memoria, y desaparecen a más tardar cuando
  termina la parte de red de Datapavan. Y «Now» pregunta a Android, sobre las apps que muestra, si cada una venía con
  el teléfono y qué app la instaló o actualizó por última vez; guarda la respuesta en memoria mientras la vista está
  abierta. Desde la 0.3.0 también guarda en memoria, para cada app y destino, cuánto se envió mientras la app estaba
  en segundo plano y mientras podía mostrar su notificación, para que «Now» pueda decir cuánto fue a cada tipo de
  destino, como rastreadores de analítica o de publicidad; y, para cada segundo, cuántos paquetes de red envió cada
  app y cuántos de ellos eran pequeños, para que «Now» pueda decir que una app siguió enviando, durante cuánto tiempo
  y a qué velocidad. También cuenta, para cada app y los últimos 15 minutos, con cuántos destinos tenía conexiones,
  cuántas veces a algo que llegó por una le siguió de inmediato algo que salió por otra, y cuántos tipos de saludo
  cifrado estaban abiertos a la vez: los destinos y los saludos, solo como códigos creados con una clave aleatoria, y
  ninguno de estos recuentos se muestra a nadie ni se escribe. Si conservas un registro de conexiones durante 7 días o
  más, el historial de una app pone los días de la app unos junto a otros en memoria, y con 30 días el historial y
  «Now» marcan algunos; lo que se leyó de días anteriores desaparece cuando se apaga la pantalla. Y guarda en memoria,
  para cada app y destino, cuándo pasaron pequeños intercambios por las conexiones de la
  app mientras no estaba en tu pantalla, con sus tamaños, y cuándo estuvo cada app por última vez en tu pantalla, pudo
  mostrar su notificación o ejecutó un servicio, para que «Now» pueda decir que una app mantuvo abierta una conexión,
  durante cuánto tiempo, hasta cuándo y con qué ritmo. En las apps cuyos destinos no se indican, lo hace para cada
  conexión, sin destino; en una herramienta para eludir bloqueos, nunca. Lo que terminó mientras la pantalla estaba
  apagada se queda hasta la próxima vez que se apague la pantalla. Solo en Android 10, también guarda en memoria
  cuándo avisó Android por última vez de un cambio en uno de cuatro tipos de acceso de otra app que allí no deja leer
  a ninguna app (mostrar sobre otras aplicaciones, acceso al uso, instalar aplicaciones desconocidas e iniciar una
  VPN), hasta que hayas mirado la página de Android o se detenga la VPN. Nada de ello se escribe en ningún sitio.
- **El registro de sensores** (desde la 0.3.0): cuándo estuvo en uso el micrófono o una cámara, a partir de lo que
  Android dice a todas las apps sin nombrar la app; la fuente de audio, si Android dio silencio a la grabación, si había
  una llamada en curso, si la pantalla estaba encendida y el teléfono bloqueado, y las apps que pueden haber grabado,
  deducidas de lo que había en pantalla y de qué servicios se ejecutaban (o la app que nombra el registro de Android,
  con el permiso de arriba). En Android 10 y 11, Android también le dice a Datapavan Advanced cuándo suena, está en
  curso o termina una llamada telefónica, haya grabación o no, y nunca el número. En memoria para la vista «Now»,
  durante 24 horas; allí, un uso que empezó o terminó por una de las llamadas propias de tu teléfono conserva esa hora
  durante una hora después de la llamada. Si llevas un registro de conexiones, también en él, cifrado como sus
  entradas, durante los días que elegiste: cada uso del micrófono o de una cámara con sus horas y apps, incluidas las
  llamadas hechas con una app como WhatsApp. Un uso que coincidió, en todo o en parte, con una de las llamadas propias de tu teléfono (a través de tu operador móvil, incluidas las llamadas por Wi-Fi) no tiene hora allí. Una sola entrada por
  cada día dice solo cuántos de esos usos hubo durante llamadas y durante cuántos minutos, qué apps pueden haber
  grabado, con sus minutos en tramos amplios, y qué seguía en uso cuando terminó el día; y, de cada una de estas apps,
  si tenía activado un servicio de accesibilidad, era el asistente del teléfono o era el teclado. Cuando el registro
  de Android tenía una sola app para un uso así, con el permiso de arriba, es solo esa app. Un día en el que la VPN de
  Datapavan funcionó menos de seis horas no tiene esa entrada; después de un cierre por error, el recuento empieza de
  nuevo, y lo que hubo antes no está en ninguna entrada así; y con un registro de un solo día no hay ninguna. Así,
  el registro de sensores no muestra cuándo tuviste una llamada telefónica; solo una app que graba por partes, con
  pausas entre ellas, puede dejar un hueco donde hubo una. El resto del registro de conexiones sí puede mostrarlo:
  guarda cuándo se conectó cada app, y tu app de teléfono o los servicios de Google Play pueden conectarse cuando
  llamas o te llaman; y también puede mostrarlo una app de la entrada de un día que ese día se abrió una sola vez, por
  la hora a la que se conectó. Con «No guardar nada en este teléfono», solo las sesiones desde la última vez que se
  encendió la pantalla, en memoria, y nada mientras la pantalla está apagada.
- **Una línea base para cada app, solo si la activas** (desactivada hasta que lo hagas; nunca con «No guardar nada en
  este teléfono»): como mucho diez números por app, lo máximo que envió en un día en segundo plano, en total y a cada
  tipo de destino, de los últimos 30 días más o menos, y otros tantos de los 30 anteriores. Del día de hoy, hasta que
  termine, otros diez para lo que envió en segundo plano, y diez para lo que puede formar parte de ello: lo que envió
  mientras Datapavan no podía saber si la estabas usando, o a un destino que ninguna conexión nombró. Sin hora del día
  y sin destino, solo con las fechas en que empezaron esos períodos, cuántos días contaron, cuántas horas de hoy
  cuentan, hasta seis, y desde cuándo cuenta cada tipo de destino, donde cambió la lista de rastreadores; y, en una
  app que volvió al firewall, en la que se bloqueó un rastreador o cuyos destinos no se guardaron, cuántos faltan de
  los siete días siguientes que cuentan. Los 30 días más antiguos se borran cuando terminan los más recientes, y
  «Empezar de nuevo» lo borra todo. La línea base está cifrada con una clave que solo se abre mientras el teléfono
  está desbloqueado, y sirve para que «Now» pueda decir cuándo una app envió más que en los días anteriores.
- **El widget de la pantalla de inicio, solo si pones uno ahí** (desde la 0.3.0; nunca con «No guardar nada en este
  teléfono»): Datapavan no guarda nada para él, pero tu pantalla de inicio es otra app y recibe lo que muestra el
  widget, igual que cualquiera que mire el teléfono: si la VPN de Datapavan está activada, cuántas apps que no estabas
  usando enviaron datos, y cuántos datos. No nombra ninguna app.
- **Los días con una marca, solo si dejas que el aviso cuente marcas** (desde la 0.3.0, desactivado hasta que lo
  hagas; nunca con «No guardar nada en este teléfono»): durante 28 días, en qué días se marcó una app por enviar mucho
  más que antes, para que el aviso pueda dejar de contar esa app, o dejar de contar marcas. Un día más antiguo que eso
  se borra también mientras la VPN está desactivada: más o menos cada seis horas si llevas un registro de conexiones y
  el teléfono no se ha reiniciado desde entonces; si no, la próxima vez que se inicie la parte de red de Datapavan. En
  un teléfono bloqueado, que no puede abrir el archivo, este se borra entero 28 días después de que se escribiera en él
  el último día. Está cifrado como la línea base, y borrar el registro de conexiones también lo borra.
- **Para comparar los días de una app, en el registro de conexiones** (desde la 0.3.0, solo si lo conservas durante 7
  días o más): de cada día terminado, las sumas de cada app en ese día por tipo de destino, con lo que puede haber ido
  a cada uno, y qué rastreadores se bloquearon en ella; se hacen a partir de sus entradas y desaparecen con ellas. Si
  conservas el registro durante 30 días, también contiene durante cuántas horas enteras de un día funcionó la VPN de
  Datapavan y pudo saber qué app estaba en uso, no qué horas, y que una app volvió al firewall ese día. Todo ello está
  cifrado como las entradas, y desaparece con su día.
- **Los ajustes de tu herramienta para eludir bloqueos:** si las apps pasan por ella y cuáles, el host y el puerto de la
  herramienta, y el nombre de usuario y la contraseña que Datapavan creó para ella, que están cifrados con una clave
  protegida por el almacén de claves de Android. Desde la 0.2.0, el nombre de usuario son 12 letras y dígitos aleatorios
  creados junto con la contraseña, para que los propios ajustes de tu herramienta, donde escribes ambos, no nombren a
  Datapavan; una contraseña creada antes conserva el nombre `datapavan`.
- **«Enviar las apps a través de este proxy», si lo activas** (desactivado hasta que lo hagas): para el proxy de cada red
  que elegiste, el tipo de red (como Wi-Fi o datos móviles) y el host y el puerto del proxy, nunca el nombre de la red,
  hasta que lo desactives o hasta que Datapavan lleve 90 días sin ver ese proxy en los ajustes de una red.
- **Las apps que dejas fuera del firewall,** que entonces se conectan a internet sin pasar por él: sus nombres, hasta
  que las vuelvas a incluir. Las solicitudes de una app que dejaste fuera a través del proxy PAC de Android, si hay un
  archivo PAC configurado, vuelven a entrar en el firewall con el nombre propio de ese proxy, y allí se muestran y se
  registran.
- **Los ajustes del bloqueo de rastreadores, si lo activas** (desactivado hasta que lo hagas): si está activado, si
  incluye los navegadores y las búsquedas propias de tu herramienta, cuándo termina una pausa, y las apps y
  rastreadores que permitiste, por el nombre de paquete de la app y el host del rastreador, con cuándo termina cada
  excepción. Para saber, en unos pocos hosts que sirven tanto para el rastreo como para el inicio de sesión propio de
  una app, cuál de los dos usa una app, lee los resultados del análisis de rastreadores que ya se guardan en el
  teléfono. Con «No guardar nada en este teléfono», estos ajustes quedan tras el código propio de Datapavan Advanced,
  y no se registra nada del bloqueo. Un borrado los elimina o, si la VPN está activa, cuando esta se detiene. Los
  resultados del análisis no se guardan entonces en el teléfono, así que el firewall guarda su propia copia de ellos
  en memoria, para las apps instaladas ahora, y allí permanece hasta que la VPN
  se detenga, sin escribirse nunca en ningún sitio; hasta
  que se hayan comprobado tus apps, los rastreadores que solo bloquea en apps cuyo código se comprobó no se bloquean,
  y su sección lo indica.
- **El código propio de Datapavan Advanced, si configuras uno** (necesario con «No guardar nada en este teléfono»): nunca
  el código en sí, solo un valor que lo comprueba, creado con una clave que guarda el hardware seguro del teléfono, y el
  número de intentos fallidos y cuánto tarda Advanced en bloquearse después de que lo dejas.
- **Las apps cuyos proxies elegiste registrar y las herramientas para eludir bloqueos cuyas conexiones propias elegiste
  registrar, si eliges alguna:** el nombre de paquete de cada una y cuándo se instaló por primera vez, nunca nada de sus
  conexiones, para que una app instalada de nuevo, u otra app que Android pase a contar junto con ella, no se registre
  por tu elección anterior. La elección de una herramienta se guarda mientras Datapavan no la cuente como herramienta, y
  vuelve a aplicarse en cuanto lo haga. Datapavan Advanced las muestra tras su código propio, cada elección con una forma
  de detenerla. Con «No guardar nada en este teléfono», se guardan solo en memoria, desaparecen cuando se apaga la pantalla
  y se van con un borrado; y no se registra nada de ellas, ya que el registro no guarda nada: solo cambian lo que muestra
  «Now» hasta entonces.
- **La introducción y la lista de configuración de Datapavan Advanced:** qué pasos de la introducción completaste y si
  elegiste la notificación de resumen y, desde la 0.3.0, su línea sobre el micrófono y las cámaras, el aviso de sus usos
  y que ese aviso cuente también las marcas, cada cosa desactivada hasta que la actives; y, tal como los leyó por última
  vez la VPN de Datapavan mientras funcionaba, si estaban activados la VPN siempre activada de Android y su bloqueo de
  las conexiones sin VPN, el recuento de reinicios del teléfono en ese momento (para indicar que la VPN sigue
  desactivada tras un reinicio), si Android la detuvo por última vez por otra app de VPN o desde sus ajustes (para que
  el botón pregunte antes de volver a iniciarla), cuántas veces seguidas volvió por sí sola después de que terminara su
  proceso, el tamaño de paquete más pequeño que permitió una red en cada una de sus dos últimas ejecuciones, sin nada
  que nombre una red, si Android aceptó la petición de Datapavan de volver a iniciar la VPN si se detiene, y si se
  añadieron los dos botones de Ajustes rápidos. En Android 10 también cuántas veces se le preguntó a Android, desde su
  último inicio, a qué app pertenece una conexión, cuántas veces son en un día, desde cuándo y hasta cuándo contó
  Datapavan, durante cuánto tiempo no contó nadie, cuándo se inició el teléfono, qué se te dijo de ello y si el código
  del propio teléfono tiene el error que lo causa, con la versión del sistema en la que se leyó. Esto muestra cuándo
  funcionó la VPN por última vez. Nada sobre ninguna app. La notificación de resumen, si la elegiste, se calcula en el
  teléfono a partir de lo que «Now» tiene en memoria, solo dice cuántas apps enviaron cuánto, o cuánto se envió sin
  nombre de app, y Datapavan no la guarda en ningún sitio; cuando el historial de notificaciones de Android está
  activado, Android la guarda allí 24 horas, como guarda todas las notificaciones. Desde la 0.3.0, si activas eso,
  también dice, durante cinco minutos después de que desbloquees el teléfono, cuánto tiempo como máximo estuvieron en
  uso el micrófono y las cámaras mientras la pantalla estaba apagada; y un aviso, si lo activas, dice cuántos de esos
  usos hay para ver, en un solo número con las apps que tienen una marca, si dejas que las cuente también. Los usos
  salen del registro de sensores en memoria. Ni el resumen ni el aviso nombran una app ni dicen nada de tus llamadas
  telefónicas: un uso que empezó o terminó durante una llamada, o cerca de una, no está en ellos en ese
  momento: el aviso lo cuenta solo horas después; el resumen, solo si empezó durante la llamada y sigue en curso horas
  después, y ninguno cuenta uno que empezó y terminó durante llamadas. Quien desbloquee el teléfono puede leerlos, y
  también las apps a las que permites leer tus notificaciones. Con «No guardar nada en este teléfono» no hay ninguno de
  los dos.
- **Cómo se guardan esos ajustes:** los ajustes de tu herramienta para eludir bloqueos, «Enviar las apps a través de este proxy», las apps que dejas fuera, los ajustes del
  bloqueo de rastreadores, las apps y herramientas que elegiste registrar, cómo buscan nombres las apps que van directamente y el estado propio de la VPN del punto anterior
  (los ajustes de VPN de Android tal como los leyó por última vez, el reinicio en el que funcionó, si su lugar lo ocupó otra VPN o lo ocupaste tú, sus recuentos y los botones
  añadidos; los pasos de la introducción y la elección del resumen se quedan en un archivo propio sin cifrar, que no dice nada sobre ninguna app) se guardan juntos en un
  archivo, cifrado con la clave que también guarda qué apps pasan por cada configuración de WireGuard: la guarda el almacén de claves de Android, se abre incluso con el
  teléfono bloqueado, y el archivo nunca se incluye en copias de seguridad ni se traslada a otro teléfono. Una copia de los archivos del teléfono no muestra nada de ellos
  salvo que quien la hizo pueda ejecutar código como Datapavan Advanced en ese teléfono. Si esa clave llega a perderse, como después de que se restablezca el almacén de claves
  del teléfono, estos ajustes desaparecen: Datapavan retiene todas las apps, y lo indica en una notificación que no nombra nada, hasta que elijas en su pantalla.
- **Las configuraciones de WireGuard que añades,** como máximo ocho: el texto de cada una, que contiene su clave privada
  y su servidor, y el nombre que le diste, cifrados con una clave que guarda el almacén de claves de Android (en el chip
  de seguridad independiente del teléfono, si tiene uno), en un almacenamiento que nunca se incluye en copias de
  seguridad ni se traslada a otro teléfono. Junto a ellas, también cifrado, con una clave que se abre incluso con el
  teléfono bloqueado: qué apps pasan por cada una, cuál es la predeterminada y si sus apps llegan directamente a tu red
  local. Con «No guardar nada en este teléfono», las configuraciones
  quedan bajo una segunda clave, que solo se abre con el teléfono desbloqueado: si Datapavan
  se vuelve a iniciar con el teléfono bloqueado, sus apps esperan hasta que lo desbloquees, y una notificación, que no
  nombra ninguna configuración, lo indica. Al eliminar una configuración se borran su texto y su nombre; si elegiste que sus apps esperen, sus nombres se conservan
  hasta que les des otra vía. La foto de un código QR que la cámara del teléfono toma para Datapavan se borra en cuanto
  se lee, también cuando no contiene ningún código o cancelas; una imagen que eliges de tu galería se queda allí,
  y Datapavan indica que contiene la clave de la configuración.

## Datapavan Basic no puede abrir conexiones de red

Datapavan Basic, en ninguna de sus versiones, solicita el permiso INTERNET, así que el propio Android le impide abrir
conexiones de red. La compilación falla si algún componente intenta añadir ese permiso. Como cualquier
app, aún puede pasar información a otra app cuando se lo pides, por ejemplo cuando abres un enlace.

Lo que hace Android por sí mismo queda fuera del control de Datapavan. En los teléfonos con los servicios de Google, Play Protect puede dar a Google información sobre las apps que instalas desde cualquier origen, incluida Datapavan, y puede enviarle una app desconocida para que la compruebe. Puedes desactivar parte de esto en los ajustes de Play Protect, en Play Store. La comprobación de hardware de Datapavan también puede hacer que Android contacte con Google: en los teléfonos que obtienen sus claves de certificación del servidor de aprovisionamiento de Google, una comprobación que ya no encuentra ninguna le pide más a Android (Android 13 avisa al servicio de aprovisionamiento y, desde Android 14, es el almacén de claves el que se las pide a ese servicio), y Android las obtiene por su propia conexión. Datapavan no envía nada por su cuenta.

## A qué se conecta Datapavan Advanced

Datapavan Advanced, desde la 0.2.0, reenvía el tráfico de tus apps a donde ellas lo envían, a través del firewall en
el teléfono; nada de él se nos envía. Por su cuenta, busca los nombres que piden las apps que van directamente. De
forma predeterminada usa Oblivious DoH: cada consulta se cifra en el teléfono para un servidor DNS (el «destino») y se
envía a través de un retransmisor gestionado por otro operador en otro país. El retransmisor ve tu dirección, pero no
la consulta; el destino ve la consulta, pero no tu dirección. Los retransmisores y destinos predeterminados son el
retransmisor de Numa en Alemania con el destino de Cloudflare en Estados Unidos, y el retransmisor de crypto.sx en
Fastly con el destino de dnscry.pt en Alemania; puedes verlos y cambiarlos en Datapavan Advanced. Cuando el primer par
tarda en responder, Datapavan pregunta también al segundo, así que ambos destinos pueden ver ese nombre. Cuando no
responde ninguno de los dos pares, la consulta va del mismo modo a través de tu herramienta para eludir bloqueos, si
está activada: la herramienta no puede leerla. Cuando eso tampoco responde, o no hay ninguna herramienta activada,
Datapavan pregunta directamente a otros servidores DNS, con cifrado: primero a los propios operadores de los destinos
(Cloudflare y dnscry.pt de forma predeterminada) y después a los servidores de su lista que no filtran nada. Cada uno
de ellos ve tu dirección y los nombres. «Estricto» no lo impide; la pantalla Red nombra el servidor mientras dura. En
su lugar, puedes elegir un servidor DNS cifrado de una lista, cada uno con su operador, su país, lo que dice que
registra y lo que bloquea, o indicar el tuyo, que Datapavan prueba con una consulta antes de guardarlo; ese servidor
DNS ve entonces tu dirección y los nombres. Cuando el servidor DNS que elegiste no responde, Datapavan usa Oblivious
DoH y luego los demás, salvo que hayas activado «Solo este servidor DNS». Cuando ninguno de ellos responde en tu red,
Datapavan usa el servidor DNS de tu red, que puede ver los nombres; Datapavan lo indica mientras dura. También lo usa
durante unos nueve segundos al iniciarse o tras un cambio de red, si la red bloquea los retransmisores mientras tu
herramienta está activada pero sin conexión. Con «Estricto» activado nunca lo usa. Los nombres de tu propia red (una
impresora, un router) siempre van al servidor DNS de tu red, y un nombre bajo el propio dominio de tu red solo va allí
cuando internet no lo conoce. Datapavan no guarda ninguna lista de los nombres que buscan las apps, aparte del
registro de conexiones, si llevas uno; guarda las respuestas en memoria hasta un día. Los servidores DNS cambian sus
claves aproximadamente a diario, así que Datapavan, al iniciarse, obtiene primero la clave actual del primer servidor
DNS. Ese servidor ve entonces tu dirección, pero ninguna consulta, y podría suponer que los nombres que un
retransmisor le trae momentos después son tuyos. En su lugar ve la dirección de tu herramienta para eludir bloqueos,
si está activada y trae la clave en menos de un segundo. Los primeros nombres esperan la clave, y pasan a la siguiente
vía cifrada después de 3,4 segundos como máximo. Las demás claves, y las que hayan cambiado desde entonces, se
obtienen unos minutos después, o de inmediato si los nombres las necesitan. Cuando un servidor DNS tarda más de un
segundo en responder, Datapavan también le pide, por la misma vía, la lista de los servidores raíz de internet, para
saber si esa vía sigue funcionando. Esa consulta es igual en todos los teléfonos y no contiene ningún nombre que hayan
buscado tus apps.

Desde la 0.3.0, puedes activar «Only Oblivious DoH». Mientras está activado, un nombre que busca Datapavan va por
Oblivious DoH, directamente o a través de tu herramienta, o no recibe respuesta: no pregunta a ninguno de los otros
servidores DNS de arriba, ni al de tu red, salvo por los nombres de la red en la que estás. Eso también se aplica a
los nombres de los servidores de tu herramienta y de tus servidores WireGuard, y en Android 10 a las búsquedas de
todas las apps, también las de las apps de una configuración de WireGuard. En un Android 10 al que Datapavan ya no
puede preguntar a qué app pertenece una conexión, o pronto no podrá, no se aplica con una herramienta activada: las
búsquedas propias de la herramienta van al servidor DNS de tu red, y más tarde las de todas las apps van a través de tu
herramienta, como se dice más abajo. Mientras está activado, Datapavan no busca el nombre de un proxy que los ajustes de
Android fijan para todo el teléfono. El destino aún podría adivinarlo, como se dice arriba. Si tocas «Usar otras vías
cifradas durante una hora», los nombres vuelven a ir a esos otros servidores DNS, cifrados, y cada uno ve tu dirección y
los nombres; eso termina al cabo de una hora, o antes, cuando Oblivious DoH responda o cambie la red, y una notificación
lo indica mientras tanto, pero no con «No guardar nada en este teléfono», con el que también termina cuando se apaga la
pantalla. Algunas búsquedas nunca pasan por Datapavan, con este interruptor o sin él: las de las apps que dejaste
fuera, las de las apps que preguntan a un servidor DNS propio, y la comprobación de la red que hace el propio Android;
y con el DNS privado de Android fijado en un proveedor, los nombres de todas las apps van a ese proveedor, cuyo propio
nombre busca Android a través de Datapavan.

Con ese interruptor activado y el DNS privado fijado en un proveedor, mientras los nombres no obtienen respuesta,
Datapavan pide una vez por minuto, a través de un retransmisor, la lista de los servidores raíz de internet, como se
dice arriba, siempre que la pantalla esté encendida, para que los nombres vuelvan poco después de que vuelvan los
retransmisores. Si falta la clave del servidor DNS, primero la obtiene.

Cuando envías apps a través de tu herramienta para eludir bloqueos, sus búsquedas de nombres van a la herramienta, y
sus demás consultas DNS van a través de la herramienta por las mismas vías cifradas, así que el servidor DNS ve la
dirección de la herramienta, no la tuya. Android 10 no indica para qué app es una búsqueda, así que las búsquedas de
todas las apps van por la vía cifrada de Datapavan, y a través de tu herramienta cuando esa vía no responde. Solo los
nombres de los propios servidores de tu herramienta pueden ir a la red sin cifrar, cuando nada más responde. En un
Android 10 al que Datapavan ya no puede preguntar a qué app pertenece una conexión, las conexiones nuevas de todas las
apps van a través de tu herramienta hasta que el teléfono se reinicie, y las búsquedas propias de la herramienta van al
servidor DNS de tu red. Van allí desde algún tiempo antes de que Datapavan deje de poder preguntar, una vez que ha sacado
la herramienta de su VPN para estar preparado. Si también se usa una configuración de WireGuard, o si Android bloquea
las conexiones sin VPN, las apps que están en la VPN de Datapavan no tienen conexión hasta que el teléfono se reinicie.
Las apps que dejaste fuera siguen yendo directamente, salvo que Android lo bloquee. Datapavan lo indica antes.

Cuando la red en la que estás indica un proxy en sus propios ajustes (el de una red Wi-Fi, o el proxy del APN de una red
móvil) y una app que va directamente no puede conectarse directamente, Datapavan Advanced la conecta a través de ese
proxy, como haría Android con las apps sin Datapavan. Ese proxy es un ajuste guardado en este teléfono para esa red,
configurado por ti, por quien gestiona el teléfono o por alguien que lo tuvo, y puede ser un servicio de fuera de tu
red. Datapavan le pide que se conecte a la dirección y el puerto que pidió la app (un `CONNECT` de HTTP), sin
`User-Agent` ni ningún otro encabezado que nombre a Datapavan o a la app, y nunca con una contraseña. Solo cuando el
proxy rechaza una dirección, sin pedir una contraseña, Datapavan se lo pide por un nombre, y solo por el nombre que el
servidor DNS de Datapavan dio a esa app para esa dirección, nunca por uno cuya respuesta DNS llevaba Encrypted Client
Hello (ECH), que sirve para mantener oculto el nombre; cuando eso funciona, a ese proxy se lo pide primero por nombre.
Muchos proxies rechazan esa solicitud en todos los puertos salvo el 443 (HTTPS). Cuando el proxy la rechazó en un puerto,
y solo entonces, Datapavan pasa al proxy las solicitudes HTTP sin cifrar de una app en ese puerto en la forma que
aceptan los proxies, con el nombre del sitio (o, para una solicitud que no nombra ninguno, la dirección a la que se
conectó la app) escrito en la primera línea de cada solicitud, como las envían a través de un proxy los propios clientes
HTTP de Android sin Datapavan; no cambia nada más de lo que escribió la app, salvo el campo que indica que un cuerpo
llega en fragmentos, que se escribe en minúsculas. Para ello lee en memoria la primera línea y los campos de cada
solicitud, y guarda solo el nombre del sitio, que su servidor DNS había dado para esa dirección, mientras dura la
conexión y en el registro de conexiones, si llevas uno: nunca la dirección de la página dentro del sitio (su ruta o su
consulta). Solo lo hace con una solicitud que nombra un sitio que el servidor DNS de Datapavan dio a esa app para esa
dirección, o que no nombra ninguno, nunca con una que lleva una contraseña para el proxy o abre un WebSocket, y nunca
con un sitio que el bloqueo de rastreadores detiene; las solicitudes posteriores de esa conexión deben nombrar el mismo
sitio. Recuerda un puerto, solo en memoria y para ese proxy, solo cuando el proxy lo rechazó para al menos dos sitios
distintos en diez minutos, y entonces durante diez minutos cada vez, para que las conexiones posteriores a ese puerto
vayan de este modo desde el principio; olvida el puerto en cuanto el proxy abre un túnel hacia él, y nunca lo aprende
del rechazo de un solo sitio ni de conexiones cifradas (HTTPS). El proxy ve entonces
adónde se conectan esas apps, los nombres de la mayoría de los sitios que abren y lo que envían sin cifrar, como lo
haría una red, y puede comunicar a esos sitios la dirección del teléfono en la red en la que estás, como lo haría sin Datapavan. Nunca recibe el UDP de una app, nada de una app que envías
a través de tu herramienta para eludir bloqueos, nada que pase por una configuración de WireGuard, ninguna conexión a
una dirección de la propia red en la que estás (como tu router o tu impresora), nada hacia una dirección que sus
ajustes excluyen, ni nada hacia un nombre que excluyen cuando la app buscó ese nombre a través de Datapavan. Las
conexiones propias de una herramienta para eludir bloqueos pueden pasar por él por dirección, nunca por nombre. Nunca se
usa un proxy en el propio teléfono: suele ser el puerto local de una herramienta, y «Now» lo indica. En Android 17, se
usa un proxy en tu red local aunque no hayas permitido que Datapavan acceda a tu red local, ya que Android permitió que
Datapavan llegara a ese proxy cuando se probó;
«Now» sugiere entonces permitirlo, por si las apps no pueden conectarse. Si configuraste este proxy como tu propio proxy de privacidad, el interruptor «Enviar las apps a través de este
proxy» que aparece debajo en «Now» envía a través de él las conexiones TCP de todas las apps que van directamente, dentro
de los mismos límites, no solo cuando falla una conexión directa. Mientras está activado, ninguna de esas conexiones va
directamente: cada vez que el teléfono se une a la red, una conexión nueva espera, hasta 3 segundos, a que Datapavan
haya leído la dirección del proxy, y luego pasa por él; cuando no se puede usar ninguna dirección suya, o no llegó
ninguna en ese tiempo, la conexión falla, y «Now» lo indica, con el interruptor ahí para desactivarlo. Las conexiones
propias de tu herramienta para eludir bloqueos, y las de una app que pasa por una configuración de WireGuard, no
esperan. Las búsquedas propias de Datapavan usan el mismo proxy a su manera: primero directamente, y a través de él, por
la dirección del servidor, solo cuando no pueden conectarse directamente.

Cuando añades una configuración de WireGuard de tu proveedor de VPN, Datapavan Advanced se conecta al servidor de ese
proveedor, el que indica la configuración, para las apps que envías a través de ella; sus búsquedas de nombres van, a
través de ella, al servidor DNS de la configuración. Mientras alguna app pase por una configuración, el ping de todas
las apps, y el tráfico al que Android no asigna ninguna app, también pasan por tu configuración predeterminada, lo que
Datapavan indica, y esperan mientras no se pueda abrir. Eso vale también para tu red local. Solo lo que se envía allí
por UDP va directamente, mientras dejes que las apps de esa configuración lleguen a ella directamente; en Android 17
no va a ningún sitio. Android 10 no indica para qué app es una búsqueda, así que allí las búsquedas de todas las apps
van al servidor DNS de tu configuración predeterminada (salvo que «Only Oblivious DoH» esté activado), y ese servidor ve los nombres, también los que buscan las apps que envías a través de una herramienta para eludir bloqueos.
Mientras ese servidor no responde, las búsquedas van por las vías cifradas de Datapavan. Cuando la configuración
nombra su servidor por un nombre de host, Datapavan lo busca por las mismas vías cifradas; solo cuando ninguna
responde, y «Estricto» y «Only Oblivious DoH» están desactivados, lo busca el servidor DNS de tu red, que entonces
puede ver qué proveedor usas, y Datapavan lo indica. Datapavan lee un código QR sin el permiso de cámara: la propia app
de cámara del teléfono toma la foto por él, o eliges una imagen.

## Permisos y para qué se necesitan

| Permiso | Para qué se usa | Desde |
|---|---|---|
| Ver las apps instaladas | Listar las apps y sus permisos | v0.1 |
| Acceso a datos de uso (lo permites tú en Ajustes; opcional) | Mostrar cuántos datos ha enviado y recibido cada app, y qué apps llevas mucho tiempo sin abrir. Para ello, Datapavan solo lee los totales y la fecha en que se usó cada app por última vez, y no guarda nada de ello; Datapavan Basic nunca lee qué app abriste y cuándo. Cuando compruebas una actividad en una app, también lee los contadores de tráfico totales del teléfono, que no necesitan ningún permiso, para ver si el recuento de Android está actualizado; estos números se quedan en memoria mientras la comprobación está en pantalla | v0.1 |
| Acceso a datos de uso, en Datapavan Advanced | Saber, para cada conexión, si estabas usando su app en ese momento, si se ejecutaba con una notificación que mostraba Android (música, navegación) o ninguna de las dos cosas. Para ello, Advanced también lee el historial de Android, desde el arranque del teléfono, sobre qué app estaba en pantalla y cuándo, qué apps ejecutaban un servicio en primer plano, cuáles usaste de otras formas (por ejemplo, tocando su notificación) y cuándo se encendió o apagó la pantalla y apareció la pantalla de bloqueo; y si cada app puede mostrar notificaciones. Lo que averigua lo guarda en memoria para la vista «Now» y, si llevas un registro de conexiones, como el estado de cada entrada, durante los días que elegiste; y desde la 0.3.0, solo si los activas, en las sumas de la línea base y en los días con una marca. Desde la 0.3.0 también sirve para el registro de sensores, que guarda en memoria y en ese registro de conexiones qué apps pueden haber usado el micrófono o una cámara; y con él Advanced lee cuánto envió y recibió cada app según el recuento propio de Android, para lo que «Now» dice del tráfico fuera de la VPN, solo en memoria | Datapavan Advanced, desde la 0.2.0 |
| Estado de la red | Saber si hay una VPN activa. No permite ninguna conexión | v0.1 |
| Ocultar las superposiciones de otras apps | Desde Android 12: mientras Datapavan está en la pantalla, otras apps no pueden mostrarse encima. No permite ninguna conexión | Datapavan Basic posterior a la 0.1.2 y Datapavan Advanced |
| Detectar capturas y grabaciones de pantalla | Desde Android 14, Android avisa a Datapavan cuando se hace una captura de su pantalla y, desde Android 15, cuando se está grabando su pantalla, para que Datapavan pueda indicarlo. Datapavan nunca recibe la imagen ni la grabación, y solo guarda un recuento en memoria mientras funciona. La vista previa de la captura de Android indica entonces que Datapavan detectó la captura. No permite ninguna conexión | Ambas ediciones, desde la 0.2.0 |
| VPN (lo permites tú) | El firewall **local**. El tráfico se filtra en el teléfono y nunca se nos envía | Datapavan Advanced, desde la 0.2.0 |
| Internet | Reenviar el tráfico de otras apps a través del firewall local. Datapavan Basic nunca lo pide | Datapavan Advanced, desde la 0.2.0 |
| Notificaciones (lo permites tú, desde Android 13) | Dos avisos sobre las configuraciones de WireGuard: cuando una guardada con «No guardar nada en este teléfono» espera a que desbloquees el teléfono, y cuando Datapavan ya no puede abrir lo que guardó y retiene tus apps hasta que elijas. Uno cuando Datapavan ya no puede abrir sus propios ajustes, como ocurre cuando se restablece el almacén de claves del teléfono, y retiene tus apps hasta que elijas. Desde la 0.2.2: uno cuando la VPN de Datapavan se detuvo sin que tú la desactivaras; uno cuando Android dejó a Datapavan sin acceso a la red, hasta que el teléfono se reinicie; y en Android 10, uno cuando el teléfono necesita un reinicio antes de que Datapavan deje de preguntarle a Android a qué app pertenece una conexión, y uno cuando ya ha dejado de hacerlo. Si lo activas, uno mientras los nombres que piden las apps que van directamente van al servidor DNS de tu red, porque no responde ninguna vía cifrada. Desde la 0.3.0, con «Only Oblivious DoH»: uno mientras los nombres no reciben respuesta, si lo dejas activado, y uno mientras tienes ese interruptor en pausa, que dice hasta cuándo. Si lo eliges, y solo sin «No guardar nada en este teléfono», el resumen: cuántas apps que no estabas usando enviaron datos en los últimos 10 minutos, y cuántos, o cuántos se enviaron sin nombre de app (desde la 0.3.0, si activas también eso, además cuánto tiempo como máximo estuvieron en uso el micrófono y las cámaras con la pantalla apagada, sin nombrar ninguna app y sin nada de tus llamadas telefónicas), oculto en la pantalla de bloqueo y no enviado a un reloj Wear OS vinculado. Desde la 0.3.0, si lo activas, y solo sin «No guardar nada en este teléfono», un aviso de cuántos usos del micrófono y las cámaras con la pantalla apagada hay para ver y, si activas también eso, cuántas apps tienen una marca, en el mismo número, oculto y no enviado a un reloj del mismo modo. Ninguno de ellos nombra ninguna app, ningún proveedor ni ninguna configuración | Datapavan Advanced, desde la 0.2.0 |
| Red local (lo permites tú, desde Android 17, que lo incluye en «Dispositivos cercanos») | Desde Android 17, Android comprueba el tráfico que las apps envían a tu red local (una impresora, un televisor, la página del router) como tráfico de Datapavan Advanced, porque sale del teléfono por la VPN de Datapavan. Con este permiso, Datapavan reenvía ese tráfico para las apps que tienen ellas mismas el permiso, y lo rechaza para las demás, como haría Android. Datapavan lo pide durante la configuración y en «Now» | Datapavan Advanced, desde la 0.2.0 |
| Registro de Android de las operaciones de las apps (`GET_APP_OPS_STATS`; lo concedes tú por USB, desde una computadora, nunca en la app) | Leer el último uso que cada app hizo del micrófono y las cámaras, y cuándo registró Android por última vez que leyó el portapapeles (en Android 10, que lo pidió) o fue avisada de que había cambiado (nunca lo que contenía), del propio registro de Android, un tipo de uso cada vez. Quien tenga este permiso podría leer el último uso que cada app hizo de cada tipo de acceso, como la ubicación, los contactos, los SMS o el registro de llamadas; y, en Android 11 a 16, una app hecha para ello podría leer también el historial de ese uso que guarda Android; Datapavan no está hecho para leer ese historial y lee solo el último uso del micrófono, de las cámaras y del portapapeles. No hace nada hasta que lo concedes y aceptas en la app, y puedes retirarlo con una computadora, como muestra la guía de la app, o desinstalando la app | Ambas ediciones desde la 0.3.0, desde GitHub, F-Droid y Obtainium; no Datapavan Basic de Google Play |
| Cambiar el estado de la red | Solo en Android 10 y 11: seguir la red que hay debajo de la VPN (Wi-Fi o datos móviles) cuando cambia, porque las conexiones propias de Datapavan van dentro de su propia VPN. Desde Android 12 no se solicita | Datapavan Advanced, desde la 0.2.0 |

## Actualizaciones opcionales de las listas de rastreadores (previstas)

El propio Datapavan solo importa archivos de listas firmados. Si llegan las descargas opcionales, se
obtendrán de un sitio espejo público, y solo si activas esta opción. Como en cualquier descarga:

- el operador del sitio espejo ve tu dirección IP y la hora de la solicitud;
- el operador, y cualquiera que observe tu red, puede saber que el dispositivo usa Datapavan.

La solicitud no contiene nada sobre tu teléfono, tus apps ni tu actividad. Las actualizaciones están firmadas, y las
listas más antiguas nunca se aceptan en lugar de las más recientes. Puedes desactivar las actualizaciones e importar
los archivos de listas manualmente. Cuando existan sitios espejo, esta política nombrará a cada operador y dirá qué
registra y durante cuánto tiempo.

## Contacto

Para preguntas sobre esta política: abre una incidencia (issue) en GitHub. Para cualquier asunto delicado, usa el
formulario de informe privado indicado en [SECURITY.md](https://github.com/visadahyu/datapavan/blob/main/SECURITY.md).

**Si escribes al proyecto,** este tiene tu dirección de correo y lo que escribiste. El correo está en el propio
servidor del proyecto y en la computadora del mantenedor. El mantenedor lo lee, y puede usar un servicio de IA como
ayuda para atenderlo. Se borra cuando el asunto queda cerrado, como muy tarde al cabo de un año, o en cuanto lo
pidas. Si el proyecto hace público algo de él, lo que se publica es el error comunicado, y nunca quién lo comunicó.
