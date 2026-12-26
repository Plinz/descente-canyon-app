# Prévenir d'un orage le jour de la sortie : étude (24/12/2026)

Point de départ : le 14/08/2026, un orage très localisé à la Vogealle (canyon 2146), un jour de vigilance
jaune. Cette étude dit ce que chaque source aurait annoncé, avec quelle avance et à quel prix en fausses
alertes. Rien n'est codé. Les heures sont locales, sauf mention UTC.

## Ce qu'il faut retenir

- **Le jaune « orages » du matin est le signal le plus complet** : il était posé pour 94 % des averses
  violentes tombées sur un bassin de canyon pendant quatre étés. Mais il est posé 28 % des jours, et
  l'averse ne vient sur le bassin que 7 fois sur 100.
- **L'orange ne sert presque à rien ici** : il en couvre 5 %.
- **L'alerte de prévision déjà dans l'app en voit la moitié** le matin même, un tiers la veille.
- **Le radar arrive trop tard et trop souvent** : 22 min d'avance médiane, 82 % de fausses alertes les jours
  d'orage, et pas de réseau dans la plupart des canyons.
- **La vigilance se lit sans clé d'API**, 20 s après sa diffusion.

## 1. Sources Météo-France

| | Vigilance | Radar (paquet et ciblée) | PIAF |
| --- | --- | --- | --- |
| Contenu | Couleur par département, phénomène et heure, aujourd'hui et demain | Lame d'eau et réflectivité | Pluie prévue de 5 à 195 min |
| Licence | Licence Ouverte 2.0 | Licence Ouverte 2.0 | Non indiquée sur data.gouv |
| Quota | 60 requêtes/min | 100/min (paquet), 850 par 5 min (ciblée) | 100/min |
| Format | JSON, environ 100 Ko | BUFR 1 km ; HDF5 500 m pour la lame d'eau | GRIB2, 0,01° |
| Rythme | 6 h et 16 h au moins, puis selon la situation (3,2 par jour l'été, 10 au plus) | 5 min (paquet : 15 min) | 5 min |
| Délai | **20 s mesurées** (dépôt ouvert) | Non documenté | 10 min annoncées |
| Historique | Depuis le 28/11/2022 | 20 h | 5 jours |
| Outre-mer | Voir ci-dessous | Antilles, Réunion, Nouvelle-Calédonie | Métropole seulement |
| Clé | Non, par le dépôt ouvert | Oui | Oui |

- **Dépôt ouvert.** `meteofrance.s3.sbg.io.cloud.ovh.net/data/vigilance/` est présenté comme une archive,
  mais il est alimenté en direct. Sur les 323 bulletins du 1er septembre au 24 décembre, 322 y étaient en
  moins d'une minute et un seul 17 min après. Météo-France ne garantit pas ce délai : sa documentation
  renvoie à l'API pour le temps réel. L'API reste donc le secours prévu.
- **Outre-mer.** Pour la Guadeloupe, la Martinique, la Guyane, La Réunion et Mayotte, le flux est un zip de
  PDF, sans couleur lisible par un programme. Seules la Nouvelle-Calédonie et la Polynésie sont en JSON, et
  le catalogue n'y a pas de canyon. 149 canyons d'outre-mer n'auraient donc qu'un lien vers le site officiel.
- **Non vérifié** : le délai du radar et de PIAF par l'API (il faut une clé), et la licence de PIAF.

### Radar européen (OPERA)

EUMETNET publie sans clé, sous CC BY 4.0, une image de l'Europe toutes les 5 min (réflectivité maximale,
1 km, 2 à 3 Mo) sur `s3.r1.cloud.eumetsat.int/openradar-24h`. Délai médian mesuré : 4,5 min le 23/12,
12,4 min le 24/12. Elle couvre la France, l'Espagne et la Suisse, mais aucun radar italien. Archive depuis
2012, arrêtée au 11/11/2026 à l'ancienne adresse.

## 2. Espagne, Italie, Suisse

**MeteoAlarm** (EUMETNET) réunit les avertissements officiels des trois pays, sans clé.

| Pays | Canyons | Zones | Remarque |
| --- | --- | --- | --- |
| Espagne (AEMET) | 537 | Zones d'avis, plus fines que la province | Niveaux jaune, orange, rouge |
| Suisse (MétéoSuisse) | 314 | Vallées, contours fournis | MétéoSuisse n'annonce pas ses avertissements dans ses données ouvertes |
| Italie (Aeronautica Militare) | 520 | Régions entières | Le flux précise qu'il ne s'agit pas de l'alerte officielle de la Protection civile |

Conditions (CC BY 4.0, avec des obligations) :

- moins de 5 min de retard en moyenne sur MeteoAlarm, jamais plus de 10 ;
- heure d'émission, source « EUMETNET – MeteoAlarm » et lien vers meteoalarm.org ;
- une phrase d'avertissement imposée sur les délais.

L'Italie a aussi le bulletin de criticité de la Protection civile (zones d'alerte, CC BY 4.0, une fois par
jour vers 16 h). Le même flux MeteoAlarm couvre l'Autriche, le Portugal, la Grèce, la Slovénie et l'Allemagne.

## 3. Architecture

1. **Serveur, toutes les 5 min.** Lire l'index du dépôt ; s'il a changé, lire le bulletin. Garder les orages,
   la pluie-inondation et les crues.
2. **Du bassin au département.** 127 canyons ont un bassin à cheval sur deux départements ou trois : on prend
   la couleur la plus forte parmi ceux que touche le bassin.
3. **Publication.** Une entrée `warnings` dans le manifeste signé, comme `rivers`. Elle porte l'heure du
   bulletin et celle de la dernière lecture par le serveur : une lecture arrêtée se voit donc sur le téléphone.
4. **Téléphone.** Il lit le fichier à l'ouverture de la fiche ou de la sortie, et avec l'alerte de sortie.

**Charge du VPS (2 Go).** Vigilance et MeteoAlarm : environ 1 s et 30 Mo par passage. Radar OPERA : 0,12 s de
calcul et 100 Mo par image, soit 750 Mo à télécharger par jour. Les deux tiennent.

### Avertir sans service push

Limites documentées par Android :

- **En veille profonde**, WorkManager attend les fenêtres de maintenance, de plus en plus espacées. Une alarme
  exacte sonne quand même (7 par heure au plus).
- **App peu ouverte** : WorkManager est limité à 10 min de travail par 4 h, 12 h ou 24 h selon l'usage.
- **Sans réseau, rien n'arrive.** Dans un canyon encaissé, aucune alerte n'est donc promise.

Mesure sur émulateur, veille profonde forcée, tâche et alarme prévues toutes les 15 min :

| Essai | WorkManager | Alarme exacte |
| --- | --- | --- |
| 35 min, sans alarme (autorisation absente) | Aucun passage ; parti moins d'une minute après la sortie de veille | Non posée |
| 32 min, avec alarme | Deux passages, 1,6 s après chaque alarme | Deux sur deux à l'heure, réseau disponible |

WorkManager seul n'est donc pas passé. Dans le second essai, c'est sans doute l'alarme qui lui a ouvert la voie :
Android lève les limites de l'app quelques secondes quand elle sonne. Un vrai téléphone peut être plus strict selon
la marque, et l'autorisation « Alarmes et rappels » peut manquer : il faut alors garder WorkManager en repli.

Conséquence : le rappel utile est celui d'**avant le départ**.
L'app sait déjà poser des alarmes exactes pour les heures de retour ; une relecture 2 h avant le départ peut
s'appuyer dessus au lieu de WorkManager.

## 4. Journées rejouées

Averse violente : au moins 15 mm en une heure sur un point du bassin, entre 9 h et 19 h (radar corrigé par les
pluviomètres, COMEPHORE, 1 km). C'est un indice de crue subite, pas un compte d'accidents. Période : juin à
septembre, de 2023 à 2026, soit 488 jours et 1 771 canyons de métropole.

### Vogealle, 14/08/2026

| Heure | Fait |
| --- | --- |
| 13/08, 6 h | Jaune orages annoncé pour le lendemain, de 14 h à 20 h |
| 13/08 | La prévision donne un orage le 14 à 14 h |
| 14/08, 6 h | Jaune orages de 13 h à 20 h. Il ne passera jamais en orange |
| 12 h 45 | Première averse forte (20 mm/h) à moins de 10 km |
| 14 h 10 | L'averse violente touche le bassin |
| 14 h à 15 h | 44 mm sur le bassin (7 km²), puis 43 mm l'heure suivante |

L'alerte de prévision ajoutée le 23/12 aurait donc prévenu la veille, si la sortie était dans l'app.

### Quatre étés

| Signal | Jours avec alerte | Averses vues | Alertes suivies d'une averse |
| --- | --- | --- | --- |
| Jaune ou plus, bulletin de 6 h | 28 % | 94 % | 7 % |
| Jaune ou plus, veille 16 h | 22 % | 86 % | 9 % |
| Orange ou rouge, 6 h | 1 % | 5 % | 10 % |

Sur les 12 107 sorties réelles (jours où un débit a été signalé), les chiffres sont proches : jaune 27 % des
sorties, 93 % des averses vues. Un canyon reçoit une averse violente 45 fois plus souvent un jour jaune (7,2 %)
qu'un jour vert (0,16 %). Le vert ne garantit pourtant rien : 987 averses sont tombées sur un département vert
à 6 h ; pour 276 d'entre elles, le jaune est arrivé avant la pluie, environ 2 h plus tôt.

### Comparaison avec l'alerte actuelle de l'app

45 canyons les plus parcourus, tous les jours d'été.

| Signal, le matin | Jours avec alerte | Averses vues |
| --- | --- | --- |
| Alerte actuelle (orage prévu ou 20 mm) | 10 % | 53 % |
| Jaune orages | 30 % | 94 % |
| L'un ou l'autre | 32 % | 96 % |

La veille, l'alerte actuelle en voit 33 % et le jaune 87 %. Les prévisions archivées sont les plus fraîches de
chaque heure : le chiffre du matin est donc un peu optimiste.

### Radar, 13 journées à 5 min

Neuf journées orageuses et quatre ordinaires. Avance comptée avec 13 min de délai (image et serveur),
sans celui du téléphone. Une première averse sans rapport peut gonfler l'avance.

| Règle | Avance médiane | Au moins 30 min | Alertes suivies d'une averse |
| --- | --- | --- | --- |
| 20 mm/h sur le bassin | −8 min | 2 % | 27 % |
| 20 mm/h à moins de 10 km | 22 min | 45 % | 18 % |
| 50 mm/h à moins de 20 km | 37 min | 55 % | 16 % |
| 20 mm/h à moins de 10 km, jours ordinaires | 2 min | 17 % | 3 % |

PIAF prolonge l'image de 3 h et ferait peut-être mieux, mais il n'a que 5 jours d'historique : impossible de le
rejouer. Il faudrait l'archiver un été avant de juger.

## 5. Lots proposés

1. **Vigilance de Météo-France sur la fiche et la sortie**, avec une relecture avant le départ. Métropole, sans clé.
2. **Espagne, Suisse, Italie** par MeteoAlarm, avec ses mentions obligatoires.
3. **Archivage de PIAF pendant l'été 2027**, sans rien montrer, pour le juger à l'automne. Demande une clé.
4. **Radar en notification : à écarter.**

Règles d'affichage pour tous les lots :

- l'heure du bulletin est toujours écrite ;
- le vert s'accompagne de « un orage local reste possible » ;
- un bulletin qui ne couvre plus l'heure demandée ne montre plus de couleur ;
- aucune alerte à un proche.

## 6. Lot 1 : choix et réalisation (26/12/2026)

Choix : sortie avec une ligne (version A), notification N3 (jaune sans son, une fois par sortie ; orange et rouge
avec son), fiche avec une ligne fixe plus voyante (variante retenue : bandeau plein sous la photo dès le jaune, rien en vert ni sans bulletin récent ni outre-mer :
l'app montre une information, jamais son absence). Les avertissements n'existent que si
« Alarmes et rappels » est autorisé : sans elle, la relecture arriverait n'importe quand, elle est donc coupée.
L'affichage, lui, reste.

Précisions trouvées en codant :

- **L'heure du bulletin suffit pour le dire périmé.** Sur 1 484 jours, il en est sorti un vers 6 h et un vers 16 h
  dans plus de 99,5 % des cas. Un bulletin est périmé si celui de 6 h ou de 16 h, plus une heure, aurait dû le
  remplacer. Le fichier ne porte donc pas d'heure de lecture, et un serveur arrêté, une source arrêtée ou un
  téléphone sans réseau se voient de la même façon.
- **Une alerte encore en cours reste affichée** même si le bulletin est périmé, avec son heure. Seul le vert disparaît.
- **571 des 1 874 bassins français** ont été corrigés depuis les contours du rejeu (recouvrement sous la moitié). Sans
  eux, le résultat tient : jaune 28,0 % des jours, 94,4 % des averses vues, 6,3 suivies pour 100.
- **Trois relectures** par sortie, à l'heure exacte : 2 h avant le départ, au départ, au début de la marche.

## Sources

- [Vigilance, data.gouv.fr](https://www.data.gouv.fr/datasets/vigilance-meteorologique)
- [API vigilance](https://confluence-meteofrance.atlassian.net/wiki/spaces/OpenDataMeteoFrance/pages/854065180)
  et [données expertisées](https://confluence-meteofrance.atlassian.net/wiki/spaces/OpenDataMeteoFrance/pages/874741792)
- [Données radars](https://confluence-meteofrance.atlassian.net/wiki/spaces/OpenDataMeteoFrance/pages/670924818)
  et [API paquet radar](https://confluence-meteofrance.atlassian.net/wiki/spaces/OpenDataMeteoFrance/pages/853770430)
- [PIAF, données de prévision](https://confluence-meteofrance.atlassian.net/wiki/spaces/OpenDataMeteoFrance/pages/621019138)
- [Quotas des API](https://www.data.gouv.fr/organizations/meteo-france/dataservices)
- [Conditions de MeteoAlarm](https://meteoalarm.org/en/live/page/terms-and-conditions)
- [Radar européen ouvert](https://eumetnet.github.io/openradardata-documentation/)
- [Limites d'Android en arrière-plan](https://developer.android.com/topic/performance/power/power-details)
