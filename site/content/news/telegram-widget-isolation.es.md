---
title: "Telegram aísla en Android los widgets de mensajes de los bots tras un fallo denunciado que su director ejecutivo niega"
date: 2026-11-12
categories: ["flaws"]
params:
  source: "GitHub: Telegram-Android"
  link: "https://github.com/TelegramMessenger/Telegram-Android/commit/21f7d109da6ab3506c9e9577f98c6a38771ab335"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/11/researchers-claim-two-rce-exploits-that.html"
  what: "Los nuevos widgets de Telegram permiten a los bots enviar pequeños programas que se ejecutan dentro de un chat en el dispositivo del usuario. Dos días después de que los bots pudieran enviarlos, una cuenta llamada V12 publicó un vídeo que afirmaba que cualquier mensaje podía ya ejecutar código. El código fuente publicado por Telegram para Android 13.2.2 trasladó entonces el motor de los widgets a un proceso aislado propio, con un filtro de llamadas al sistema. Una empresa de seguridad, NebuSec, dice que logró sacar código más allá de ese filtro de dos maneras, mostradas en un servidor de pruebas."
  why: "El código del widget de un bot se ejecuta en el propio teléfono, así que su seguridad depende del entorno aislado de Telegram; por ahora, en el servicio real solo los bots aprobados pueden enviar widgets."
  disputed: "Pavel Durov, director ejecutivo de Telegram, escribió que el problema no existe, que nadie podía ser hackeado solo por recibir un mensaje porque antes había que iniciar un servicio de terceros, y que incluso eso estaba totalmente corregido en el servidor; su publicación es anterior a lo que afirma NebuSec. NebuSec retiene por ahora los detalles de los fallos y no dice a qué podía llegar el código. En el código fuente publicado de la 13.2.2, el filtro bloquea los procesos nuevos pero solo registra las demás llamadas de su lista, según comprobó The Hacker News."
---
