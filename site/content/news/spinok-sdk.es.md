---
title: "Hallan el SDK SpinOk, con funciones de software espía, en apps con 421 millones de descargas"
date: 2023-05-29
categories: ["data", "malware"]
params:
  source: "Doctor Web"
  link: "https://news.drweb.com/show/?i=14705"
  source2: "BleepingComputer"
  link2: "https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/"
  what: "Doctor Web encontró en 101 apps de Google Play un SDK de marketing que podía listar y subir archivos y leer o reemplazar el contenido del portapapeles. Dice que una versión posterior eliminó esas funciones. BleepingComputer informa de que se retiraron todas menos una de las diez apps más descargadas de la lista."
  why: "El código que un desarrollador añade para publicidad puede llegar a tus archivos y al portapapeles, y la propia app no da ninguna señal de ello."
  disputed: "No está claro si los editores de las apps sabían lo que hacía el SDK. La cifra de 421 millones es un total de todas las apps, y algunas solo tenían el módulo en ciertas versiones."
---

## Contexto

Los desarrolladores de apps suelen añadir a sus apps kits de desarrollo de software (SDK) de otras empresas, para tener funciones o para ganar dinero. Ese código se ejecuta con el mismo acceso que la app en la que está, y el usuario normalmente no puede verlo. SpinOk se ofrecía como un SDK de marketing, pensado para mantener el interés de los usuarios en una app con minijuegos, tareas y premios y sorteos prometidos.

## Qué pasó

El 29 de mayo de 2023, la empresa antivirus Doctor Web informó de que había encontrado funciones de software espía en este SDK, al que llamó Android.Spy.SpinOk. Al iniciarse, el módulo contacta con su servidor y le envía muchos datos técnicos del dispositivo, entre ellos datos de los sensores que pueden ayudarle a detectar un emulador y cambiar su comportamiento para eludir a los investigadores; por la misma razón, ignora la configuración de proxy del dispositivo. El servidor devuelve direcciones web que el módulo abre para mostrar banners publicitarios.

El módulo también da capacidades adicionales al código JavaScript de esas páginas publicitarias: enumerar los archivos de carpetas elegidas, comprobar si existe un archivo o una carpeta, tomar un archivo del dispositivo y copiar o sustituir el contenido del portapapeles. Doctor Web explica que esto permite a los operadores del módulo obtener información y archivos confidenciales, por ejemplo archivos a los que puede acceder la app que lo aloja, añadiendo el código adecuado a una página publicitaria.

Doctor Web encontró el módulo, y varias variantes, en 101 apps de Google Play con al menos 421 290 300 descargas en total, y avisó a Google. Entre las más descargadas estaban Noizz y Zapya, con al menos 100 millones de instalaciones cada una, y VFly, MVBit y Biugo, con al menos 50 millones cada una. En Zapya, el módulo solo estuvo presente de la versión 6.3.3 a la 6.4, no en la actual 6.4.1. SecurityWeek informó de que Google había retirado algunas de las apps.

El 15 de septiembre de 2023, Doctor Web añadió que SpinOk se había puesto en contacto con ella para revisar las funciones que causaron la detección, y que SpinOk publicó después la versión 2.4.2 del módulo, que no tiene las funciones de software espía.

## A quién afecta

Los usuarios de Android de las apps de Google Play que llevaban el módulo. Doctor Web dice que algunas aún lo llevaban en el momento de su informe, otras solo en ciertas versiones y algunas se habían retirado de Google Play. Su lista completa de las 101 apps está enlazada desde su informe.

## Qué se puede hacer

Las fuentes no dan pasos concretos. La lista completa de Doctor Web muestra qué apps llevaban el módulo y, en algunos casos, qué versiones, como Zapya de la 6.3.3 a la 6.4.

## Qué se discute o no se sabe

Las fuentes no dicen si los desarrolladores de las apps sabían lo que podía hacer el SDK. Doctor Web describe lo que el módulo podía hacer, no con qué frecuencia usaron sus operadores estas funciones ni qué se llevaron. La cifra de 421 millones es el total de descargas de las apps, y algunas apps solo llevaban el módulo en algunas versiones, así que no es un recuento de teléfonos afectados. Doctor Web dice que la versión 2.4.2 de SpinOk está libre de estas funciones.

## Fuentes

- Doctor Web, [Android apps containing SpinOk module with spyware features installed over 421,000,000 times](https://news.drweb.com/show/?i=14705), 29 de mayo de 2023, actualizado el 15 de septiembre de 2023.
- BleepingComputer, [informe sobre las apps con SpinOk en Google Play](https://www.bleepingcomputer.com/news/security/android-apps-with-spyware-installed-421-million-times-from-google-play/), mayo de 2023.
- SecurityWeek, [Spyware Found in Google Play Apps With Over 420 Million Downloads](https://www.securityweek.com/spyware-found-in-google-play-apps-with-over-420-million-downloads/), 31 de mayo de 2023.
