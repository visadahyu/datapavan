---
title: "Germany's BSI warns owners of Keenadu-infected Android devices with a pop-up sent through the malware itself"
date: 2026-12-16
categories: ["malware"]
params:
  head: "Keenadu: Germany's BSI warns owners of infected devices"
  source: "BSI"
  link: "https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html"
  source2: "BfDI"
  link2: "https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html"
  what: "The BSI, Germany's Federal Office for Information Security, said on 16 December that for the first time it is warning people directly on their infected devices. The case is Keenadu, Android malware that comes preinstalled, mostly on low-priced tablets of lesser-known makers, and can load further malware for ad fraud, capturing search queries and full access to the device. In May the BSI ordered German internet providers to redirect the malware's traffic to the BSI's own servers, which cut the attackers off. Through that channel the BSI sent the malware commands to show a notice, which it says touches no data on the device, and it published the notice's source code. The measure was agreed with the BfDI, the federal data protection commissioner."
  why: "The BSI says its pop-up means the device is infected; it adds that a genuine one asks for no click on a link, no password and no bank details, and can be checked on the BSI's own website. It does not clean the device: Keenadu sits in the firmware, so a virus scan or a factory reset is not enough, and only a clean firmware update from the maker removes it. Until then the BSI advises not using the device and changing, from another device, the passwords used on it."
  disputed: "No dispute was found. The BSI gives no count of infected devices and names no maker or model. It says it reads no data on the devices, though it keeps records of their connections, with their IP addresses, for up to three months."
---

## Background

Keenadu is a backdoor that Kaspersky described in February 2026. It is built into the firmware of some Android tablets during the firmware build, so it is present before the device is sold, and it lets its operators control the device remotely. Germany's Federal Office for Information Security (BSI) describes it as Android malware that comes preinstalled mostly on low-priced tablets of lesser-known makers and can download further malware for online ad fraud, capturing search queries and full access to the device.

## What happened

On 16 December 2026 the BSI announced that, for the first time, it is informing people about a malware infection directly on their infected devices. The BSI redirects the traffic between infected devices and the attackers' control servers to servers of its own, a technique called sinkholing. It says that through this, the attackers have already lost access to the malware, and no further malware can be loaded this way. The BSI detects the connection attempts and passes them to the relevant internet providers, so that they can notify their customers.

In addition, from 16 December 2026 a notice appears on the affected devices. The BSI says that showing it involves no access to the data on the device. dpa, as published by teltarif, describes the notice as a red warning message, shown in German and English. The measure was taken in agreement with the Federal Commissioner for Data Protection and Freedom of Information (BfDI) and with the support of Deutsche Telekom Security.

## Who is affected

Owners of Android devices infected with Keenadu whose traffic reaches the BSI's servers through German internet providers, mostly people with low-priced tablets of lesser-known makers. Kaspersky found Keenadu in the firmware of tablets of several brands, among them Alldocube's iPlay 50 mini Pro, and counted 13,715 users worldwide who had encountered Keenadu or its modules, most of them in Russia, Japan, Germany, Brazil and the Netherlands.

## What a person can do

The BSI says affected devices can be cleaned only by installing a clean firmware update, and that until then people should stop using the device. It asks anyone who sees the notice to read about the next steps on the BSI's own website. dpa reports that the BSI stresses that, because Keenadu sits in the firmware, a virus scan or a factory reset is not enough. Its list of precautions also includes disconnecting the tablet from the internet, entering no passwords or bank details on it, asking the maker whether a new firmware is available, and changing, from another trusted device, the passwords of accounts used on the tablet, in particular the Google account, email and bank accounts.

Kaspersky likewise recommends checking for a firmware update from the maker, and stopping use of the device until the firmware is replaced. It warns that installing firmware yourself can make the device unusable.

## What is disputed or not known

No dispute was found. The BSI's announcement gives no count of infected devices in Germany and names no maker or model. Kaspersky believes Keenadu entered the firmware through a supply chain attack, so the makers may not have known their devices were infected.

## Sources

- BSI, [BSI informiert Betroffene über Schadsoftware-Infektionen](https://www.bsi.bund.de/DE/Service-Navi/Presse/Pressemitteilungen/Presse2026/260316_BSI_informiert_Betroffene_Keenadu.html) (in German), 16 December 2026.
- BfDI, [short notice on the BSI's Keenadu measure](https://www.bfdi.bund.de/SharedDocs/Kurzmeldungen/DE/2026/27_BSI_Keenadu.html) (in German).
- BSI, [Keenadu](https://www.bsi.bund.de/DE/Themen/Verbraucherinnen-und-Verbraucher/Cyber-Sicherheitslage/Methoden-der-Cyber-Kriminalitaet/Botnetze/Steckbriefe-aktueller-Botnetze/Steckbriefe/Keenadu/keenadu_node.html), the BSI's page on the Keenadu botnet and its notice (in German), read 21 December 2026.
- dpa, via teltarif, [Tablet already infected at purchase: BSI warns with red popup](https://www.teltarif.de/en/bsi-keenadu-tablets-schadsoftware-android/news/108621.html) (automated English translation), 16 December 2026.
- Kaspersky Securelist, [Divide and conquer: how the new Keenadu backdoor exposed links between major Android botnets](https://securelist.com/keenadu-android-backdoor/118913/), 17 February 2026.
