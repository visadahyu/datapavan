---
title: "Lantern VPN: expuesta la clave de firma de su app para Android"
date: 2026-12-23
categories: ["vpns", "flaws"]
params:
  head: "Lantern VPN: expuesta la clave de firma de su app Android"
  source: "Lantern (GitHub)"
  link: "https://github.com/getlantern/lantern/pull/9435"
  source2: "Privacy Affairs"
  link2: "https://www.privacyaffairs.com/lantern-vpn-data-breach/"
  what: "La clave que firma la app para Android de Lantern, una VPN para eludir la censura en internet, quedó expuesta en una intrusión en diciembre, según muestran las notas de los propios desarrolladores en GitHub. Ni Privacy Affairs ni The Hacker News han encontrado indicios de que alguien haya hecho con ella un Lantern falso. Una clave nueva para Android se usa hasta el momento solo para lo que se sube a Google Play. Los archivos APK de descarga directa siguen por ahora con la clave expuesta, porque las apps instaladas tienen que aprender antes a aceptar otra. También se habrían copiado direcciones de correo de usuarios, pero eso se apoya en el resumen que un usuario de un foro hizo de un correo de Lantern, y que Privacy Affairs transmite sin haber visto el correo."
  why: "Android solo acepta una actualización si está firmada con la misma clave que la app ya instalada. Quien tenga la clave expuesta podría firmar un Lantern falso que un teléfono tomaría por una actualización auténtica de una copia firmada con esa clave. Hasta que Lantern pase a una clave nueva, una firma que coincide demuestra poco, y lo que cuenta es de dónde viene el archivo."
  disputed: "Hasta el 29 de diciembre, Lantern no había publicado ningún informe público sobre el incidente, escribe The Hacker News. No se sabe quién entró. Al parecer, cualquiera pudo escribir en el almacenamiento de las descargas de Lantern hasta el 19 de diciembre, dice la nota de un desarrollador; no se ha identificado ningún archivo alterado, y la comprobación de los archivos servidos en ese tiempo está en la lista de los desarrolladores."
---

## Contexto

El código de Lantern se desarrolla en público en GitHub, así que allí se puede seguir la limpieza posterior a la intrusión.

Quien hace una app para Android firma cada versión con una clave secreta. Cuando llega una actualización, el teléfono compara su firma con la de la app instalada y rechaza la actualización si no coinciden.

## Qué pasó

**La intrusión.** Una nota del 21 de diciembre dice que un atacante había leído ese mes un almacén de secretos de Lantern. En él estaba la clave de sus paquetes para Linux, que se sustituyó el 21 de diciembre.

**La clave de Android.** El 23 de diciembre, un desarrollador escribió que la clave de publicación de Android también había quedado expuesta. Desde ese día, Google Play solo acepta lo que sube Lantern con una clave nueva. El cambio abarca únicamente esas subidas, señala The Hacker News. Los APK de descarga directa siguen firmados con la expuesta: el actualizador de la app rechaza cualquier otra clave, de modo que un cambio repentino dejaría a esos usuarios sin actualizaciones. El paso a una clave nueva necesita un proceso propio, dice la nota. Privacy Affairs y The Hacker News comprobaron la versión de prueba del 27 de diciembre, y todavía llevaba la firma antigua.

**El almacenamiento de las descargas.** Otra nota dice que, al parecer, cualquiera pudo escribir hasta el 19 de diciembre en el almacenamiento en línea que guarda los instaladores de Lantern. Alguien que no había iniciado sesión cerró ese acceso de escritura ese día. La nota no relaciona esto con la intrusión. El 28 de diciembre, Privacy Affairs comparó los ocho instaladores actuales de la web de Lantern con las copias de GitHub y comprobó que eran idénticos. Añade que esto no puede mostrar qué servía antes el almacenamiento.

**Los datos de usuarios.** Según el resumen del usuario del foro, el atacante entró a través del ordenador de un empleado los días 15 y 16 de diciembre, y Lantern lo notó el 18. Se habrían copiado direcciones de correo, identificadores de cuenta, el estado de la suscripción, los ajustes de idioma y las fechas del primer y el último uso. El resumen no menciona contraseñas, datos de pago ni historial de navegación entre los datos copiados.

## A quién afecta

A quienes tienen Lantern en Android; los consejos de abajo son para todos ellos. Según la nota de Lantern, los APK de descarga directa, que la gente obtiene de la web de Lantern o de GitHub e instala por su cuenta, siguen con la clave expuesta. The Hacker News no encontró en las notas ninguna mención de una clave de firma expuesta para Windows, macOS o iOS.

Si el resumen es correcto, también afecta a quienes dieron a Lantern una dirección de correo. La versión gratuita funciona sin cuenta, escribe Privacy Affairs.

## Qué se puede hacer

Privacy Affairs aconseja lo siguiente, y The Hacker News dice lo mismo en los dos primeros puntos:

- Obtener Lantern y sus actualizaciones solo de un lugar oficial: Google Play, lantern.io o la página de Lantern en GitHub.
- No instalar ningún APK de Lantern que llegue por un chat, un correo o un sitio para compartir archivos, aunque el teléfono lo acepte como actualización.
- No pulsar enlaces en correos sobre Lantern. Según el resumen, el correo auténtico no contiene ninguno, y Lantern nunca pide contraseñas ni datos de pago por correo.
- Aquellos para quienes sea peligroso que se les relacione con Lantern pueden borrar sus correos, incluido el aviso sobre la intrusión, y vaciar la papelera. Al parecer, este es el consejo de la propia Lantern. Ayuda si alguien registra el buzón o el teléfono, pero no saca a nadie de una lista copiada.

Una comprobación que compara firmas, incluida la de Datapavan, no puede distinguir solo por la clave una falsificación firmada con la clave expuesta de la app auténtica.

## Qué se discute o no se sabe

Lo que se sacó de la base de datos de usuarios solo se conoce por el resumen del usuario del foro, que no da ninguna cifra de afectados. Privacy Affairs dice que no hay pruebas de que un gobierno tenga la lista.

No se sabe si Lantern ha comprobado los archivos de descarga más antiguos. Privacy Affairs no conoce ninguna copia alterada. A quienes corren un riesgo alto e instalaron Lantern desde su web antes del 19 de diciembre les sugiere usar otra herramienta hasta que Lantern lo aclare.

## Fuentes

- Lantern, [android: sign the Play bundle with the new upload key](https://github.com/getlantern/lantern/pull/9435), 23 de diciembre de 2026.
- Privacy Affairs, [Lantern VPN Breach: App Signing Key Exposed, Users Told Emails Were Taken](https://www.privacyaffairs.com/lantern-vpn-data-breach/), 28 de diciembre de 2026.
- The Hacker News, [Lantern VPN Breach Exposed Android and Linux Signing Keys, Direct APK Downloads Still Use One](https://thehackernews.com/2026/12/lantern-vpn-breach-exposed-android-and.html), 29 de diciembre de 2026.
- Lantern, [ci: publish releases to S3 via a GitHub OIDC role](https://github.com/getlantern/lantern/pull/9430), 21 de diciembre de 2026.
- Lantern, [feat: ship the apt keyring with the old and new repo signing keys](https://github.com/getlantern/lantern-server-manager/pull/37) y [feat: trust only the new repo signing key](https://github.com/getlantern/lantern-server-manager/pull/38), 21 de diciembre de 2026.
- Android Developers, [Sign your app](https://developer.android.com/studio/publish/app-signing), consultado el 30 de diciembre de 2026.
