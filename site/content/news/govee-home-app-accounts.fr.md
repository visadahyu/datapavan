---
title: "Govee Home : une seule clé pouvait ouvrir tous les comptes"
date: 2026-12-17
categories: ["data", "flaws"]
params:
  source: "Sammy Azdoufal"
  link: "https://github.com/xn0tsa/make-yourself-at-home"
  source2: "The Verge"
  link2: "https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks"
  what: "Chaque copie de Govee Home, l’appli Android des éclairages et appareils connectés de Govee, contenait la même clé secrète, et avec elle un inconnu pouvait agir au nom de n’importe quel utilisateur, a rapporté le chercheur Sammy Azdoufal le 17 décembre. Il a compté 14,8 millions de comptes avec 37,6 millions d’appareils, dont des chauffages et des bouilloires, et les coordonnées du domicile enregistrées pour 399 025 comptes. Par ailleurs, le code à quatre chiffres servant à réinitialiser un mot de passe pouvait être deviné sans limite d’essais. Govee a fermé les deux failles sur ses serveurs, les 5 et 16 novembre selon les fiches CVE, et dit n’avoir trouvé aucun signe d’abus."
  why: "Une appli est entre les mains de tout le monde ; un secret identique dans chaque copie n’en est donc pas un. Il y avait derrière plus que des lampes : une programmation qui allume les lumières au coucher du soleil avait enregistré l’emplacement du domicile, à un mètre près environ, dit Azdoufal. Ce n’est pas la mise à jour de l’appli qui a corrigé les deux failles, puisque la correction a été faite sur le serveur. Elle n’annule pas ce qu’un inconnu a pu laisser auparavant dans un compte, comme un accès partagé à un appareil."
  disputed: "Les chiffres sont ceux du chercheur. Il écrit que le tableau de suivi de Govee indiquait toutes les failles comme résolues le 14 décembre et qu’il a vérifié lui-même deux des correctifs. Govee a dit à The Verge que le travail sur les points restants se poursuit et que les correctifs devraient être entièrement en place d’ici la fin du premier trimestre 2027."
---

## Contexte

Govee est une marque de l’entreprise chinoise Shenzhen Intellirocks. Elle vend des éclairages connectés et, sous le nom GoveeLife, des appareils comme des chauffages, des bouilloires et des humidificateurs. Tous se commandent depuis une seule appli, par un seul service cloud.

Quand une personne se connecte, le serveur donne à l’appli un laissez-passer signé, appelé jeton, que l’appli présente ensuite à chaque demande. La signature ne prouve quelque chose que si la clé qui la produit reste sur le serveur.

## Ce qui s’est passé

**La clé.** Azdoufal a trouvé la clé de signature dans l’appli, la même pour tous les utilisateurs. Avec elle, écrit-il, n’importe qui pouvait fabriquer un laissez-passer valable pour n’importe quel compte, lire les noms de ses appareils, ses réseaux Wi-Fi et la disposition de ses pièces, et commander les appareils.

**Le code de réinitialisation.** Pour réinitialiser un mot de passe, l’appli demandait un code à quatre chiffres envoyé par e-mail. Azdoufal a saisi 9 801 codes faux sur son propre compte sans jamais être bloqué. Connaître l’adresse e-mail de quelqu’un suffisait pour essayer.

**Les tests.** Deux journalistes de The Verge ont accepté qu’il fasse l’essai sur leurs appareils. Depuis l’Espagne, il a écrit des mots sur les lumières de l’un des domiciles, allumé une bouilloire vide et ouvert l’eau par un programmateur fixé à un robinet de jardin. The Verge dit que les deux n’ont reçu aucun message quand leurs appareils ont été partagés avec son compte.

Il a écrit à Govee pour la première fois le 3 octobre et envoyé le rapport complet le 2 novembre. Les faux laissez-passer ont cessé de fonctionner le 5 novembre. Govee lui a versé une récompense de 26 900 dollars.

## Qui est concerné

Les personnes qui ont un compte Govee Home. La fiche CVE cite l’appli Android jusqu’à la version 7.6.21, mais dit qu’une session pouvait être falsifiée pour n’importe quel compte.

Selon le décompte d’Azdoufal, les appareils comprennent 7,97 millions d’ampoules connectées, 1,55 million de prises connectées, 282 680 chauffages et 82 550 bouilloires.

## Ce que l’on peut faire

Il n’y a rien à installer pour les deux correctifs ci-dessus. Azdoufal conseille de vérifier ce qui a pu être laissé derrière :

- Ouvrir les réglages de partage de chaque appareil et retirer tout compte inconnu. Un partage donne le contrôle de l’appareil.
- Supprimer les automatisations et les scènes que l’on n’a pas créées.
- Dissocier Alexa, Google et IFTTT si l’on ne s’en sert pas.
- Utiliser pour le compte Govee une adresse e-mail qui ne sert nulle part ailleurs.
- Avec un programmateur d’arrosage Govee, vérifier ses horaires et avec qui il est partagé.
- Ne pas laisser une bouilloire GoveeLife vide, branchée et connectée quand personne n’est là. La débrancher avant de quitter la maison.

Malwarebytes conseille aussi un mot de passe propre à ce compte, et de désactiver la position exacte pour les applis de maison connectée si les programmations fonctionnent sans elle.

## Ce qui est contesté ou inconnu

Pour mesurer l’ampleur, Azdoufal a parcouru tout l’annuaire des comptes. Il dit l’avoir fait lentement et sans intention d’utiliser les données. Govee dit n’avoir trouvé aucun élément montrant que les failles ont été exploitées ou que des données de clients ont été consultées sans autorisation. Elle qualifie la présence de la clé dans l’appli d’oubli dans son processus de développement.

La question de la bouilloire reste ouverte. Dans le test d’Azdoufal, une bouilloire vide est restée allumée plus de 90 secondes dans 8 essais sur 18, jusqu’à ce qu’il l’éteigne. Govee n’a pas pu reproduire ce résultat et a une autre explication, qu’il n’exclut pas. Depuis le 19 novembre, écrit-il, Govee limite les allumages répétés à distance et a porté de 30 secondes à une heure le blocage de la bouilloire après un chauffage à vide.

## Sources

- Sammy Azdoufal, [Make Yourself At Home](https://github.com/xn0tsa/make-yourself-at-home), 17 décembre 2026, avec [la liste des failles](https://github.com/xn0tsa/make-yourself-at-home/blob/main/FINDINGS.md).
- The Verge, [Your Govee smart Christmas lights could have given a hacker your home address](https://www.theverge.com/tech/1057665/govee-hack-fix-15-million-accounts-remote-control-shenzhen-intellirocks), 17 décembre 2026.
- NVD, [CVE-2026-127225](https://nvd.nist.gov/vuln/detail/CVE-2026-127225), 17 décembre 2026.
- NVD, [CVE-2026-127226](https://nvd.nist.gov/vuln/detail/CVE-2026-127226), 17 décembre 2026.
- Malwarebytes, [A not-so-secret key exposed every Govee smart device on the planet](https://www.malwarebytes.com/blog/bugs/2026/12/a-not-so-secret-key-exposed-every-govee-smart-device-on-the-planet), 18 décembre 2026.
