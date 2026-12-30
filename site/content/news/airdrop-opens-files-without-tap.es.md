---
title: "iPhone: un fallo de AirDrop podía abrir archivos sin tocar nada"
date: 2026-12-24
categories: ["flaws"]
params:
  head: "iPhone: fallo de AirDrop podía abrir archivos sin tocar nada"
  source: "Calif"
  link: "https://calif.io/research/airdrop"
  source2: "Apple"
  link2: "https://support.apple.com/en-us/150281"
  what: "Un fallo que Apple corrigió el 21 de diciembre podía permitir que alguien cercano se hiciera pasar por el dueño de un iPhone a través de AirDrop, de modo que el teléfono aceptaba un archivo y lo abría sin que nadie tocara nada, según informó la empresa de seguridad Calif el 24 de diciembre. En su prueba funcionó incluso con AirDrop configurado para recibir solo de contactos. Calif dice que después tomó el control del teléfono de prueba con otros tres exploits propios, que no ha publicado. La corrección está en iOS 27.3.1, y en iOS 18.7.13 para los iPhone XS, XS Max y XR. El aviso de la propia Apple describe el fallo (CVE-2026-114015) solo como un riesgo de que se intercepte el tráfico de red."
  why: "Un archivo dañino suele necesitar que una persona lo abra. Aquí, dice Calif, el teléfono lo hacía por sí solo, y el ajuste que limita la recepción a los contactos (Contacts Only) no lo impedía. La actualización cierra este fallo, pero no todo lo que describe Calif: quien ya ha entrado en un dispositivo de una cuenta de Apple puede copiar su clave de AirDrop y enviar archivos a los demás dispositivos de la cuenta, aunque estén actualizados."
  disputed: "Que el fallo alcance a AirDrop es un hallazgo de Calif, mostrado en sus propios teléfonos. The Hacker News no encontró ninguna reproducción independiente, ninguna respuesta pública de Apple a los hallazgos sobre AirDrop ni ningún informe de ataques que usen este método. La toma de control de todo el teléfono se apoya en el relato y el vídeo de Calif: los registros que publicó terminan donde se abre el archivo."
---

## Contexto

AirDrop envía archivos entre dispositivos de Apple que están cerca uno del otro. Un archivo de otra persona espera hasta que quien lo recibe toca «Aceptar». Los archivos entre dispositivos con la sesión iniciada en la misma cuenta de Apple se aceptan automáticamente, dice la guía de Apple. Calif añade que un archivo así también se abre, en la app que se ocupa de su tipo.

Para saber quién envía, los dos dispositivos se muestran certificados, una especie de documento de identidad digital. El fallo estaba en cómo los comprobaba el software de Apple.

## Qué pasó

**El fallo de los certificados.** El 21 de diciembre, Apple publicó iOS 27.3.1 y escribió que un atacante en una posición privilegiada de la red podría interceptar el tráfico. Calif estudió la corrección y comprobó que el mismo defecto afectaba a AirDrop: un portátil podía pasar por el dueño del teléfono sin tener ninguna de sus claves. En su vídeo, un iPhone 18 Pro con iOS 27.3 acepta y abre un PDF que nadie ha tocado. Un iPhone 15 Pro con iOS 27.2.1 hizo lo mismo. Un teléfono con la 27.3.1 rechazó la identidad falsificada.

**Una clave robada.** La segunda vía no necesita el fallo, y la actualización no la cierra. Quien ya controla un dispositivo puede copiar la clave que este usa para AirDrop y aparecer después como un dispositivo auténtico de la misma cuenta. En la prueba de Calif, un teléfono con iOS 27.3.1 aceptó y abrió un PDF enviado de esta manera.

**Otro fallo distinto.** Calif menciona además otro fallo, sin relación con la comprobación de certificados, que un desconocido que pase cerca podría usar y que sigue funcionando en iOS 27.3.1. Dice que lo está comunicando a Apple y no da detalles hasta que esté corregido.

## A quién afecta

Según Calif, a los iPhone con iOS 27.3 y versiones anteriores que tengan AirDrop activado. Mostró el fallo en dos iPhone, con la 27.3 y la 27.2.1. El atacante tiene que estar cerca y necesita dos registros de la cuenta de Apple del dueño. Calif dice que no son secretos: un iPhone los muestra a las personas guardadas en sus contactos.

Apple ofrece iOS 27.3.1 para el iPhone 11 y posteriores, e iOS 18.7.13 para los iPhone XS, XS Max y XR. The Hacker News recoge la corrección de los certificados también para iPad, Mac y otros dispositivos de Apple, pero las pruebas de AirDrop solo se hicieron con iPhone.

Los responsables de BoringSSL, la biblioteca de código abierto en la que se basa el componente de Apple, dicen que solo está afectada la integración de Apple y que los demás que usan la biblioteca no tienen que hacer nada.

## Qué se puede hacer

- Instalar la actualización en todos los dispositivos con la sesión iniciada en la misma cuenta de Apple, no solo en el teléfono. Calif dice que un dispositivo débil pone en peligro a los demás.
- En un dispositivo que no se pueda actualizar, desactivar la recepción en AirDrop (Receiving Off). Calif dice que esto también ayuda si una clave fue robada antes.
- Rechazar una solicitud de AirDrop que no se esperaba, aunque el nombre resulte familiar.
- El modo de aislamiento, un ajuste del iPhone que da protección adicional, hizo que el teléfono preguntara antes en la prueba de Calif. Aun así, la solicitud podía parecer enviada desde el propio dispositivo o por un contacto.

## Qué se discute o no se sabe

El aviso de Apple no menciona AirDrop. Calif se reserva los tres exploits que siguieron a la apertura del archivo, así que otros todavía no pueden comprobar esa parte.

No está claro qué permite el otro fallo. Calif lo nombra entre las formas de conseguir los dos registros; The Hacker News lo entiende como una forma de hacer llegar un archivo sin que nadie toque nada.

## Fuentes

- Calif, [AirDrop Me If You Can](https://calif.io/research/airdrop), de Stefan Esser, 24 de diciembre de 2026.
- Apple, [About the security content of iOS 27.3.1 and iPadOS 27.3.1](https://support.apple.com/en-us/150281), 21 de diciembre de 2026.
- Apple, [About the security content of iOS 18.7.13 and iPadOS 18.7.13](https://support.apple.com/en-us/150283), 21 de diciembre de 2026.
- The Hacker News, [iOS Certificate Flaw Could Let Nearby Attackers Force iPhones to Open AirDrop PDFs Without a Tap](https://thehackernews.com/2026/12/researchers-exploit-ios-certificate.html), 25 de diciembre de 2026.
- BoringSSL, [Apple Advisory: December 21, 2026 (BoringSSL Not Affected)](https://boringssl.googlesource.com/boringssl/+/refs/heads/main/docs/advisories/2026-12-21.md), 21 de diciembre de 2026.
- Apple, [Use AirDrop to send items to nearby Apple devices](https://support.apple.com/en-in/guide/iphone/-iphcd8b9f0af/ios), consultado el 28 de diciembre de 2026.
