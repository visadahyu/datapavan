---
title: "Govee Home: una sola clave podía abrir cualquier cuenta"
date: 2026-12-17
categories: ["data", "flaws"]
params:
  source: "Sammy Azdoufal"
  link: "https://github.com/xn0tsa/make-yourself-at-home"
  source2: "The Verge"
  link2: "https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks"
  what: "Cada copia de Govee Home, la app de Android para las luces y los electrodomésticos inteligentes de Govee, llevaba la misma clave secreta, y con ella un desconocido podía actuar como cualquier usuario, según informó el investigador Sammy Azdoufal el 17 de diciembre. Contó 14,8 millones de cuentas con 37,6 millones de dispositivos, entre ellos calefactores y hervidores, y las coordenadas del hogar guardadas de 399 025 cuentas. Aparte, el código de cuatro cifras para restablecer una contraseña se podía adivinar sin límite de intentos. Govee cerró los dos agujeros en sus servidores, el 5 y el 16 de noviembre según los registros CVE, y dice que no ha encontrado indicios de uso indebido."
  why: "Una app está en manos de todos, así que un secreto que es igual en cada copia no es un secreto. Detrás había más que lámparas: una programación que enciende las luces al ponerse el sol había guardado dónde está la casa, con un margen de alrededor de un metro, dice Azdoufal. Lo que arregló los dos agujeros no fue actualizar la app, porque la corrección se hizo en el servidor. Esta no deshace lo que un desconocido pudiera haber dejado antes en una cuenta, como el acceso compartido a un dispositivo."
  disputed: "Las cifras son del propio investigador. Escribe que el registro de seguimiento de Govee daba por resueltos todos los hallazgos el 14 de diciembre y que él mismo comprobó dos de las correcciones. Govee dijo a The Verge que sigue trabajando en los hallazgos restantes y que las correcciones deberían estar aplicadas por completo a finales del primer trimestre de 2027."
---

## Contexto

Govee es una marca de la empresa china Shenzhen Intellirocks. Vende luces inteligentes y, como GoveeLife, aparatos como calefactores, hervidores y humidificadores. Todos se manejan desde una sola app a través de un solo servicio en la nube.

Cuando una persona inicia sesión, el servidor da a la app un pase firmado, llamado token, que la app muestra después con cada petición. La firma solo demuestra algo si la clave que la genera se queda en el servidor.

## Qué pasó

**La clave.** Azdoufal encontró la clave de firma dentro de la app, la misma para todos los usuarios. Con ella, escribe, cualquiera podía crear un pase válido para cualquier cuenta, leer los nombres de sus dispositivos, sus redes wifi y la distribución de sus habitaciones, y controlar los dispositivos.

**El código para restablecer.** Para restablecer una contraseña, la app pedía un código de cuatro cifras enviado por correo electrónico. Azdoufal introdujo 9801 códigos erróneos en su propia cuenta y nunca se le bloqueó. Para intentarlo bastaba con conocer la dirección de correo de alguien.

**Las pruebas.** Dos periodistas de The Verge aceptaron que probara con sus dispositivos. Desde España escribió palabras en las luces de una de las casas, encendió un hervidor vacío y abrió el agua mediante un temporizador colocado en un grifo de jardín. The Verge dice que no recibieron ningún mensaje cuando sus dispositivos se compartieron con la cuenta de él.

Escribió a Govee por primera vez el 3 de octubre y envió el informe completo el 2 de noviembre. Los pases falsificados dejaron de funcionar el 5 de noviembre. Govee le pagó una recompensa de 26 900 dólares.

## A quién afecta

A las personas con una cuenta de Govee Home. El registro CVE nombra la app de Android hasta la versión 7.6.21, pero dice que se podía falsificar una sesión para cualquier cuenta.

Según el recuento de Azdoufal, entre los dispositivos hay 7,97 millones de bombillas inteligentes, 1,55 millones de enchufes inteligentes, 282 680 calefactores y 82 550 hervidores.

## Qué se puede hacer

No hay que instalar nada para las dos correcciones anteriores. Azdoufal aconseja revisar lo que pudo quedar atrás:

- Abrir los ajustes de uso compartido de cada dispositivo y quitar cualquier cuenta desconocida. Compartir un dispositivo da control sobre él.
- Borrar las automatizaciones y escenas que uno no haya creado.
- Desvincular Alexa, Google e IFTTT si no se usan.
- Usar para la cuenta de Govee una dirección de correo que no se use en ningún otro sitio.
- Con un temporizador de riego de Govee, revisar sus horarios y con quién está compartido.
- No dejar un hervidor GoveeLife vacío, enchufado y conectado cuando no haya nadie. Desenchufarlo antes de salir de casa.

Malwarebytes aconseja también una contraseña propia para la cuenta, y desactivar la ubicación exacta para las apps del hogar inteligente si las programaciones funcionan sin ella.

## Qué se discute o no se sabe

Para medir el alcance, Azdoufal recorrió todo el directorio de cuentas. Dice que lo hizo despacio y no para usar los datos. Govee dice que no encontró indicios de que los fallos se hubieran explotado ni de que se hubiera accedido sin autorización a datos de clientes. Califica la clave en la app de descuido en su proceso de desarrollo.

Lo del hervidor es una cuestión abierta. En la prueba de Azdoufal, uno vacío siguió encendido más de 90 segundos en 8 de 18 intentos, hasta que él lo apagó. Govee no pudo reproducirlo y tiene otra explicación, que él no descarta. Desde el 19 de noviembre, escribe, Govee limita los encendidos remotos repetidos y ha alargado de 30 segundos a una hora el bloqueo del hervidor tras calentarse en seco.

## Fuentes

- Sammy Azdoufal, [Make Yourself At Home](https://github.com/xn0tsa/make-yourself-at-home), 17 de diciembre de 2026, con [la lista de hallazgos](https://github.com/xn0tsa/make-yourself-at-home/blob/main/FINDINGS.md).
- The Verge, [Your Govee smart Christmas lights could have given a hacker your home address](https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks), 17 de diciembre de 2026.
- NVD, [CVE-2026-127225](https://nvd.nist.gov/vuln/detail/CVE-2026-127225), 17 de diciembre de 2026.
- NVD, [CVE-2026-127226](https://nvd.nist.gov/vuln/detail/CVE-2026-127226), 17 de diciembre de 2026.
- Malwarebytes, [A not-so-secret key exposed every Govee smart device on the planet](https://www.malwarebytes.com/blog/bugs/2026/12/a-not-so-secret-key-exposed-every-govee-smart-device-on-the-planet), 18 de diciembre de 2026.
