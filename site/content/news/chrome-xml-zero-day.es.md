---
title: "Google corrige un fallo de Chrome ya explotado en ataques, en la versión 157.0.8103.50"
date: 2026-11-09
categories: ["flaws"]
params:
  head: "Chrome 157.0.8103.50 corrige un fallo ya explotado"
  source: "Google Chrome Releases"
  link: "https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html"
  source2: "SOCRadar"
  link2: "https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/"
  what: "Google dijo que sabe que existe un exploit en circulación para CVE-2026-125350, un fallo de uso después de liberar memoria en el procesamiento de XML de Chrome, y lo corrigió el 9 de noviembre en Chrome 157.0.8103.50, también en Chrome para Android. La agencia estadounidense CISA lo añadió a su lista de fallos explotados el 10 de noviembre."
  why: "Otros navegadores basados en Chromium llevan el código vulnerable hasta que sus propios fabricantes publiquen la corrección."
  disputed: "Google no ha dicho a quién se atacó ni cómo se entrega el exploit, y puede mantener restringidos los detalles del fallo hasta que la mayoría de los usuarios haya actualizado."
---

## Contexto

Un día cero es un fallo que los atacantes aprovechan antes de que haya una corrección disponible. Chrome, como otros navegadores, procesa documentos XML y puede transformarlos con hojas de estilo XSLT. Un uso después de liberar (use-after-free) es un error de memoria: el programa sigue usando memoria después de liberarla, lo que puede permitir a un atacante que controle lo que llena esa memoria corromper el estado del navegador, como explica SOCRadar.

## Qué pasó

El lunes 9 de noviembre de 2026, Google actualizó el canal estable de Chrome a la 157.0.8103.50/.51 para Windows y Mac y a la 157.0.8103.50 para Linux, con nueve correcciones de seguridad. Una de ellas, CVE-2026-125350, tiene gravedad «alta» y se describe solo como «use after free in XML». Google escribió: «Google es consciente de que existe un exploit para CVE-2026-125350 en circulación». Según la nota de la versión, el fallo lo comunicaron dos partes, la segunda de forma anónima el 6 de noviembre.

El mismo día, Google publicó Chrome 157.0.8103.50 para Android, que se distribuyó en Google Play en los días siguientes; Google dice que las versiones de Android contienen las mismas correcciones de seguridad que las versiones de escritorio correspondientes, salvo que se indique lo contrario.

SOCRadar, una empresa de inteligencia de amenazas, informó el 11 de noviembre de que la Agencia de Ciberseguridad y Seguridad de las Infraestructuras de Estados Unidos (CISA) añadió el fallo a su catálogo de vulnerabilidades explotadas conocidas el 10 de noviembre, con el 24 de noviembre como plazo para que las agencias civiles federales de EE. UU. lo corrigieran. Lo calificó como el octavo día cero de Chrome explotado en 2026. A partir de la corrección pública de Chromium, SOCRadar atribuye el error a la copia de libxslt incluida en Chrome, la biblioteca que aplica las hojas de estilo XSLT; Google no ha confirmado esa lectura.

## A quién afecta

Chrome anterior a la 157.0.8103.50 en Android, Windows, Mac y Linux, y anterior a la 156.0.8078.96 en el canal Extended Stable para Windows y Mac. SOCRadar señala que las primeras compilaciones de Chrome 157, publicadas el 3 de noviembre como 157.0.8103.38/.39, siguen siendo vulnerables. Todos los navegadores basados en Chromium llevan el código vulnerable hasta que su creador distribuye la corrección: SOCRadar informa de que Vivaldi publicó actualizaciones para escritorio y Android con fecha del 10 de noviembre, mientras que Microsoft, Brave y Opera aún no habían vinculado públicamente ninguna versión a este fallo.

## Qué se puede hacer

Actualiza Chrome a la 157.0.8103.50 o posterior; en Android, a través de Google Play. SOCRadar señala que Chrome descarga las actualizaciones en segundo plano, pero la corrección solo surte efecto después de reiniciar el navegador. Quienes usen otro navegador basado en Chromium deben consultar las notas de la versión de ese navegador en lugar de dar por hecho que una versión reciente incluye la corrección.

## Qué se discute o no se sabe

Google no ha nombrado a los atacantes, sus objetivos ni la escala de los ataques, ni ha explicado cómo se entrega el exploit. SOCRadar dice que el contenido web manipulado es la vía más probable, pero lo califica de inferencia, y señala que Google no ha dicho si los ataques combinaron este fallo con otro para escapar del sandbox de Chrome. Google dice que el acceso a los detalles del error puede seguir restringido hasta que la mayoría de los usuarios actualicen, y más tiempo si el error está en una biblioteca de terceros que usan otros proyectos y que aún no lo han corregido; SOCRadar informó de que, al 11 de noviembre, no se había publicado ninguna corrección de la biblioteca libxslt original. No se ha confirmado si otros programas que incorporan libxslt tienen el mismo fallo.

## Fuentes

- Google Chrome Releases, [Stable Channel Update for Desktop](https://chromereleases.googleblog.com/2026/11/stable-channel-update-for-desktop_018223192.html), 9 de noviembre de 2026.
- SOCRadar, [CVE-2026-125350: Google Fixes Exploited Chrome XML Zero-Day](https://socradar.io/blog/cve-2026-125350-google-chrome-xml-0day/), 11 de noviembre de 2026.
- Google Chrome Releases, [Chrome for Android Update](https://chromereleases.googleblog.com/2026/11/chrome-for-android-update_01533302390.html), 9 de noviembre de 2026.
