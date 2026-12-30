---
title: "Se descubrió que claves de firma de plataforma de fabricantes de teléfonos firmaban malware para Android"
date: 2022-12-01
categories: ["malware", "flaws"]
params:
  head: "Malware para Android firmado con claves de los fabricantes"
  source: "BleepingComputer (on Google's Android partner report)"
  link: "https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/"
  source2: "The Register"
  link2: "https://www.theregister.com/2022/12/05/compromised_android_keys/"
  what: "El equipo de seguridad de Android de Google enumeró diez muestras de malware firmadas con claves de plataforma filtradas, las claves que pueden dar a una app acceso de nivel de sistema. Entre las identificadas había claves de Samsung, LG, Revoview y MediaTek; no se identificó a los propietarios de algunas otras."
  why: "Una app firmada con una clave así puede pedir los mismos privilegios que el sistema, con amplio acceso a los datos del teléfono."
  disputed: "Google dijo que los fabricantes de teléfonos habían tomado medidas para proteger a los usuarios y que no vio indicios de este malware en Google Play. Informaciones de entonces dijeron que algunas de las claves filtradas aún se usaban para firmar apps."
---

## Contexto

Cada fabricante de teléfonos Android firma el núcleo de su sistema con una clave propia, su certificado de plataforma. La alerta de Google explica que este certificado firma la aplicación «android» de la imagen del sistema, que se ejecuta con un identificador de usuario con muchos privilegios, android.uid.system, y tiene permisos del sistema, entre ellos permisos para acceder a los datos del usuario. Cualquier otra app firmada con el mismo certificado puede pedir ejecutarse con ese mismo identificador y obtener así el mismo nivel de acceso. BleepingComputer añade que esos privilegios incluyen gestionar llamadas en curso, instalar o eliminar apps y reunir información sobre el dispositivo.

## Qué pasó

Łukasz Siewierski, ingeniero de ingeniería inversa del equipo de seguridad de Android de Google, encontró malware firmado con certificados de plataforma de varios fabricantes de dispositivos Android. Su informe, presentado en el gestor de incidencias de la Android Partner Vulnerability Initiative y público para el 1 de diciembre de 2022, enumeraba diez muestras de malware con sus hashes SHA-256 y los certificados con que se firmaron.

Buscando los hashes en VirusTotal, BleepingComputer descubrió que algunos de los certificados pertenecían a Samsung Electronics, LG Electronics, Revoview y MediaTek. No se pudo determinar a quién pertenecían los demás. Las empresas de seguridad de VirusTotal detectaron las muestras como troyanos que muestran anuncios, ladrones de información, Metasploit y droppers, que pueden instalar más malware. BleepingComputer publicó los nombres de paquete de las diez muestras.

El informe de Google pedía a cada fabricante afectado que sustituyera el certificado por un nuevo conjunto de claves, que investigara cómo se filtró y que firmara el menor número posible de apps con el certificado de plataforma, para que reemplazarlo costara menos si volvía a ocurrir.

## A quién afecta

El informe se refiere a los dispositivos Android cuyos fabricantes tenían certificados de plataforma entre los diez. Las fuentes no dicen qué modelos de dispositivo, cuántos teléfonos ni dónde se encontraron las muestras: en una tienda de apps, en sitios de terceros o en ataques dirigidos. Google dijo a ambos medios que no había indicios de que el malware estuviera o hubiera estado en Google Play.

## Qué se puede hacer

Google aconsejó a los usuarios asegurarse de usar la versión más reciente de Android. Dijo que los fabricantes de teléfonos habían puesto protecciones para sus usuarios, que su Build Test Suite, que analiza las imágenes del sistema, detecta las claves comprometidas y que Google Play Protect detecta el malware. Mishaal Rahman, citado por The Register, advirtió que no se puede confiar en que una app venga del fabricante real si se filtró el certificado de plataforma de ese fabricante, y desaconsejó instalar esas apps desde sitios de terceros, fuera de Google Play o de la tienda de confianza del propio fabricante.

## Qué se discute o no se sabe

No se sabe cómo llegaron los certificados a firmar malware: BleepingComputer escribió que no había información sobre si los atacantes los robaron o si alguien con acceso autorizado firmó las apps. Google dijo que todas las partes afectadas habían sido informadas y habían tomado medidas para limitar el impacto en los usuarios. Sin embargo, BleepingComputer comprobó que al menos el certificado filtrado de Samsung se seguía usando para firmar apps, y The Register informó de que, a 1 de diciembre, algunos de los certificados filtrados seguían en uso para firmar.

## Fuentes

- BleepingComputer, [Samsung, LG, Mediatek certificates compromised to sign Android malware](https://www.bleepingcomputer.com/news/security/samsung-lg-mediatek-certificates-compromised-to-sign-android-malware/), 1 de diciembre de 2022.
- The Register, [Google warns stolen Android keys used to sign info-stealing malware](https://www.theregister.com/2022/12/05/compromised_android_keys/), 5 de diciembre de 2022.
