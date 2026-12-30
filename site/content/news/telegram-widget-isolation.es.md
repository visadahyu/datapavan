---
title: "Telegram aísla en Android los widgets de mensajes de los bots tras un fallo denunciado que su director ejecutivo niega"
date: 2026-11-12
categories: ["flaws"]
params:
  head: "Telegram aísla los widgets de bots tras un fallo denunciado"
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Los nuevos widgets de Telegram permiten a los bots enviar pequeños programas que se ejecutan dentro de un chat en el dispositivo del usuario. Dos días después de que los bots pudieran enviarlos, una cuenta llamada V12 publicó un vídeo que afirmaba que cualquier mensaje podía ya ejecutar código. El código fuente publicado por Telegram para Android 13.2.2 trasladó entonces el motor de los widgets a un proceso aislado propio, con un filtro de llamadas al sistema. Una empresa de seguridad, NebuSec, dice que logró sacar código más allá de ese filtro de dos maneras, mostradas en un servidor de pruebas."
  why: "El código del widget de un bot se ejecuta en el propio teléfono, así que su seguridad depende del entorno aislado de Telegram; por ahora, en el servicio real solo los bots aprobados pueden enviar widgets."
  disputed: "Pavel Durov, director ejecutivo de Telegram, escribió que el problema no existe, que nadie podía ser hackeado solo por recibir un mensaje porque antes había que iniciar un servicio de terceros, y que incluso eso estaba totalmente corregido en el servidor; su publicación es anterior a lo que afirma NebuSec. NebuSec retiene por ahora los detalles de los fallos y no dice a qué podía llegar el código. En el código fuente publicado de la 13.2.2, el filtro bloquea los procesos nuevos pero solo registra las demás llamadas de su lista, según comprobó The Hacker News."
---

## Contexto

En noviembre de 2026, Telegram presentó los widgets: pequeños bloques interactivos que los bots envían dentro de los mensajes de chat. La documentación de Telegram dice que el JavaScript de un widget se ejecuta en el dispositivo del usuario en QuickJS, un pequeño motor de JavaScript, nunca en un navegador, dentro de un sandbox sin acceso a la red, y que en el servicio en producción los widgets solo funcionan por ahora en el chat privado con el bot; el resto funciona en el servidor de pruebas de Telegram.

## Qué pasó

Los bots pudieron empezar a enviar widgets en la semana anterior al 17 de noviembre, informa The Hacker News. Dos días después, una cuenta llamada V12 publicó un vídeo en X afirmando que cualquier mensaje de Telegram podía usarse ya para ejecutar código a distancia. Telegram dijo que el problema de esa primera demostración se había corregido y que la corrección había llegado a todos los usuarios.

El 12 de noviembre de 2026, Telegram publicó el código fuente de Telegram for Android 13.2.2 (7303). En él, el motor de widgets se ejecuta como un servicio aparte en un proceso aislado; un comentario en el manifiesto de la app dice «sin permisos, archivos ni red; un proceso por cada widget». El motor recibió también un filtro seccomp, que puede bloquear o registrar las llamadas al sistema que hace el proceso.

El 13 de noviembre, Pavel Durov, director ejecutivo de Telegram, publicó sobre la «supuesta RCE en los nuevos widgets de TG para Android/Windows»: «El problema no existe. Nadie podía ser hackeado solo por recibir un mensaje. Primero tenías que iniciar activamente un servicio de terceros». Añadió que incluso eso estaba totalmente parcheado en el lado del servidor.

Más tarde, una empresa de seguridad, NebuSec, publicó un análisis técnico según el cual sus investigadores lograron ejecutar código fuera del nuevo filtro de dos formas: una mediante un error de los widgets que el filtro no cubre, y otra encadenando un error de los widgets con un error del kernel del teléfono. En su vídeo, el widget de un bot en la 13.2.2 (7303) elude el filtro y abre la calculadora del teléfono; lo ejecutaron en un servidor de pruebas de Telegram, ya que en el servicio en producción solo los bots aprobados pueden enviar widgets. The Hacker News informó de ello el 17 de noviembre.

## A quién afecta

Los usuarios de Telegram para Android (y, según la publicación de Durov, de la app de Windows) que reciben widgets de bots. Un colaborador del proyecto telegram-bot-api escribió que por ahora los bots en general no pueden usar widgets ni siquiera en chats privados; The Hacker News no encontró ningún mensaje posterior que dijera que se había levantado ese límite.

## Qué se puede hacer

El director ejecutivo de Telegram dice que el problema se parcheó por completo en los servidores de Telegram. Kaspersky, según informa The Hacker News, dijo que detectó una presunta explotación de un fallo de los widgets cuando la gente visitaba algunos canales de Telegram, en la que un script descargaba el malware WebRAT, y aconsejó no ejecutar widgets hasta que se publique una corrección. Su advertencia no nombra el fallo ni la versión afectada.

## Qué se discute o no se sabe

Durov dice que el problema no existe; su publicación fue anterior a la demostración de NebuSec. NebuSec se reserva los detalles, no nombra ningún CVE, no dice si comunicó los errores a Telegram, ni a qué más podía llegar su código aparte de abrir la calculadora, ni si el usuario tenía que iniciar antes el bot o tocar el widget. The Hacker News comprobó que, en el código fuente publicado de la 13.2.2, el filtro está en modo de auditoría: sigue bloqueando el inicio de nuevos programas o procesos, pero las demás llamadas de la lista solo las registra y las deja ejecutarse. El código publicado lo confirma, con el comentario «Auditoría por ahora». No se ha demostrado si la versión que instala la gente usa el mismo ajuste, y no figura ninguna versión corregida. El informe de Kaspersky no vincula la actividad que vio con ninguna de las dos demostraciones.

## Fuentes

- Telegram, [update to 13.2.2 (7303)](https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335), repositorio Telegram-Android en GitHub, 12 de noviembre de 2026.
- The Hacker News, [Researchers Claim Two RCE Exploits That Bypass Telegram's New Android Defenses](https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html), 17 de noviembre de 2026.
- Pavel Durov, [publicación en su canal de Telegram](https://t.me/s/durov/560), 13 de noviembre de 2026.
- Telegram, [Telegram Widgets](https://core.telegram.org/bots/widgets), consultado el 21 de diciembre de 2026.
