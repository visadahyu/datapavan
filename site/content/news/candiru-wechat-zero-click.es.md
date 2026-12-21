---
title: "Citizen Lab halla un exploit sin clic para WeChat en Android que Candiru parece haber producido; corregido en la 8.0.80"
date: 2026-12-17
categories: ["spyware", "flaws"]
params:
  source: "Citizen Lab"
  link: "https://citizenlab.ca/research/candirus-zero-click-exploit-against-android-wechat-users/"
  source2: "The Hacker News"
  link2: "https://thehackernews.com/2026/12/candiru-linked-wechat-exploit-enabled.html"
  what: "Citizen Lab informó el 17 de diciembre de que la empresa de software espía Candiru parece haber producido un exploit que ejecutaba código dentro de WeChat para Android con todos los privilegios de la app. Una URL de avatar manipulada y una solicitud de amistad activaban dos fallos en los servidores de WeChat y cuatro en la app, uno de ellos en una copia desactualizada de la biblioteca SQLCipher; a la víctima le bastaba con abrir WeChat o volver a él. Citizen Lab encontró la consola del exploit y sus registros en un servidor que parecía operado por Candiru. Los registros mostraban que el exploit se lanzó contra números de Israel, Finlandia, China y Yemen, pero Citizen Lab estima que probablemente ningún cliente de Candiru usó el servidor y que pudo servir para desarrollo, pruebas o demostraciones del producto."
  why: "Citizen Lab avisó a Tencent el 1 de octubre y verificó que la cadena estaba bloqueada en los servidores de WeChat a más tardar el 10 de octubre. También comprobó que la app instalada desde Google Play era vulnerable. Las correcciones de la app llegaron primero en una reedición de la 8.0.79 y luego en la 8.0.80 y versiones posteriores. Citizen Lab insta a instalar las últimas actualizaciones; The Hacker News recomienda comprobar que se tiene la 8.0.80 o posterior, porque la cifra 8.0.79 por sí sola no indica qué compilación tiene un teléfono. Ignorar o rechazar la solicitud de amistad no protegía."
  disputed: "Tencent dijo a WIRED, según The Hacker News, que el impacto fue limitado, que se ha aplicado una corrección completa y que los usuarios no necesitan hacer nada; no dio cifras. Ni los registros ni el informe de Citizen Lab muestran que algún teléfono se infectara, y no se sabe si algún cliente llegó a usar el exploit contra personas reales. Integrity Partners, que compró los activos de Candiru en 2025, no respondió a WIRED."
---
