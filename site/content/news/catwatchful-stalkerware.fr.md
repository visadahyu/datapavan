---
title: "L’appli espion Catwatchful expose les données des téléphones de 26 000 victimes"
date: 2025-07-02
categories: ["spyware", "flaws"]
params:
  head: "Appli espion Catwatchful : fuite de données, 26 000 victimes"
  source: "TechCrunch"
  link: "https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/"
  source2: "Eric Daigle (the researcher)"
  link2: "https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/"
  what: "Un chercheur a trouvé une faille exposant environ 62 000 identifiants de clients de cette appli Android cachée, qui prend photos, messages, position et audio en direct. TechCrunch a fait état de données de téléphones d’environ 26 000 victimes et a parlé d’au moins la cinquième opération de logiciel espion touchée par une fuite de données cette année-là."
  why: "Ces applis se cachent sur le téléphone, et les données privées qu’elles prennent peuvent ensuite fuiter depuis les serveurs du vendeur lui-même."
  disputed: "Le vendeur la présente comme un logiciel de surveillance des enfants. L’opérateur n’a pas répondu à TechCrunch."
---

## Contexte

Un stalkerware est un logiciel espion qu’une personne ayant un accès physique à un téléphone y installe, souvent pour surveiller son conjoint ou sa conjointe sans son consentement. TechCrunch note que ces applis sont interdites dans les boutiques d’applis et que ce type de surveillance non consentie est illégal. Catwatchful se présente comme une appli de contrôle parental, mais son propre site promettait qu’elle est « invisible » et « indétectable ».

## Ce qui s’est passé

Le 9 juin 2025, Eric Daigle, chercheur en sécurité au Canada, a ouvert un compte d’essai gratuit chez Catwatchful et a étudié le fonctionnement du service. Les photos, enregistrements audio et autres données des victimes étaient stockés dans Firebase, de Google, tandis que les informations des comptes passaient par une API web distincte appartenant à l’opérateur. Cette API présentait une faille d’injection SQL. Grâce à elle, Daigle a pu lire toute la table des clients : les adresses e-mail et les mots de passe, stockés en clair, d’environ 62 000 comptes Catwatchful. Il a écrit que cela donnait le contrôle de tous les comptes du service.

Il a transmis sa découverte à TechCrunch. TechCrunch a vu une copie de la base de données datant de début juin, qui contenait les adresses e-mail et les mots de passe de plus de 62 000 clients et les données téléphoniques d’environ 26 000 appareils de victimes, certains enregistrements remontant à 2018. Il a publié son article le 2 juillet 2025, le même jour que le billet de Daigle, et a qualifié Catwatchful d’au moins la cinquième opération de logiciel espion cette année-là à avoir laissé fuiter ses données.

TechCrunch a installé le logiciel espion sur un appareil Android virtuel sans données réelles et a confirmé que les données du téléphone étaient envoyées vers une instance Firebase utilisée par l’opération. Après que TechCrunch a remis à Google des copies du logiciel malveillant, Google a dit avoir ajouté des protections à Google Play Protect, qui avertit désormais les utilisateurs lorsqu’il détecte Catwatchful ou son installateur. Interrogé sur Firebase, Google a dit le 25 juin qu’il enquêtait ; au moment de la publication, les données y étaient toujours hébergées. L’entreprise qui hébergeait l’API a suspendu le compte de l’opérateur, ce qui a brièvement arrêté le service, mais celui-ci est revenu chez un autre hébergeur. Daigle rapporte qu’un filtre bloquant l’injection SQL a été mis en place le 27 juin. TechCrunch a remis une copie de la base de données au service de notification de fuites de données Have I Been Pwned.

## Qui est concerné

L’appli fonctionne sous Android. TechCrunch rapporte que la plupart des appareils compromis se trouvaient au Mexique, en Colombie, en Inde, au Pérou, en Argentine, en Équateur et en Bolivie, dans cet ordre. Le logiciel espion récupère les photos, les messages et la position en temps réel des victimes, et peut écouter par le micro et utiliser les caméras avant et arrière.

## Ce que l’on peut faire

TechCrunch conseille d’établir un plan de sécurité avant d’agir, car désactiver un logiciel espion peut alerter la personne qui l’a installé, et renvoie à la Coalition Against Stalkerware pour obtenir de l’aide. Il indique que Catwatchful, même caché, peut être révélé en tapant 543210 sur le clavier de l’appli Téléphone puis en appuyant sur appeler : s’il est installé, l’appli apparaît à l’écran. TechCrunch renvoie aussi à son guide général pour trouver et supprimer un logiciel espion Android. Google Play Protect avertit désormais au sujet de Catwatchful et de son installateur.

## Ce qui est contesté ou inconnu

Le vendeur commercialise l’appli comme un logiciel de contrôle parental. La personne que TechCrunch a identifiée comme gérant le service a ouvert ses e-mails mais n’a pas répondu, et TechCrunch n’a vu aucun signe clair que les clients seraient informés de la fuite.

## Sources

- TechCrunch, [Data breach reveals Catwatchful 'stalkerware' is spying on thousands of phones](https://techcrunch.com/2025/07/02/data-breach-reveals-catwatchful-stalkerware-spying-on-thousands-android-phones/), 2 juillet 2025.
- Eric Daigle, [Taking over 60k spyware user accounts with SQL injection](https://ericdaigle.ca/posts/taking-over-60k-spyware-user-accounts/), 2 juillet 2025.
