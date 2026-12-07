# Lot D : zones sans source connue, et solutions de repli (07/12/2026)

Suite de `extension-stations-2026-12.md` (passe complète). Recherche de pluie journalière et de débits
pour Madère, les Açores, la Grèce, les Baléares, l'Andalousie, les Canaries, Oman et la Turquie.
Récupération seule : aucun entraînement, rien de branché.

Besoins : pluviomètres à moins de 25 km, historique depuis 2015, lecture à J-1 au plus tard,
réutilisation permise dans une app gratuite. « Comptes rendus » = depuis 2023, jeu `dataset-v13e`.
« Canyons » = ceux qui ont une position.

## Résumé

| Zone | Comptes rendus | Résultat | Couverture à ≤ 25 km (canyons / comptes rendus) |
|---|---|---|---|
| Madère | 338 | **LREC retenue** (réutilisation vue par courriel) | 53/53 · 338/338 |
| Baléares | 182 | **AEMET retenue** | 24/24 · 182/182 |
| Grèce continentale | 130 | rien d'utilisable | 0 |
| Crète | 125 | **Direction des eaux de Crète retenue** | 32/39 · 115/125 |
| Açores | 103 | rien d'utilisable (temps réel sans historique) | 0 |
| Andalousie | 56 | **RIA, AEMET, SAIH Guadalquivir et Hidrosur retenues** (pluie **et débits**) | 34/35 · 56/56 |
| Canaries | 42 | **AEMET et Cabildo de Tenerife retenues** | 48/48 · 42/42 |
| Oman, Turquie | 28, 26 | rien de simple | 0 |

**Débits** : SAIH Guadalquivir (59 stations depuis 2000, toutes avec une surface de bassin) et Hidrosur
(36 stations depuis 1997, 32 avec une surface calculée depuis le relief). Rien d'exploitable dans les autres zones de ce lot.

## Madère

| Source | Accès | Licence | Période | Retard | Couverture | Verdict |
|---|---|---|---|---|---|---|
| **LREC** (Laboratório Regional de Engenharia Civil), <https://www.lrec.pt/index.php/mapas/DadosMeteorologicos> | export public sans clé (formulaire, xlsx) | aucune licence sur le site ; **réutilisation dans l'app gratuite réglée par courriel** (07/12/2026) ; citer « LREC » | 2015 → (16 stations actives depuis 2016 au plus tard) | quelques minutes (pas de 10 min) | 67 stations, 61 actives ; 338/338 comptes rendus à moins de 5 km | **retenue** |
| IPMA, observations 24 h, `api.ipma.pt/open-data/observation/meteorology/stations/observations.json` | sans clé | usage sans but lucratif avec mention de la source | 24 dernières heures seulement | 1 h | 18 stations ; 338/338 | écartée : pas d'historique |
| IPMA, climat par commune, `…/observation/climate/precipitation-total/` | sans clé | idem | — | — | continent seulement | écartée |
| Zenodo 24585814, 41 pluviomètres reconstitués | fichier xlsx | CC BY 4.0 | 1937 à 09/2017 | — | non comptée | écartée : s'arrête en 2017 |
| GHCNh (NOAA), Funchal `POM00008521` | sans clé | données SYNOP de l'IPMA | 2015-2026 (années contrôlées complètes) | ~5 jours | 1 station ; 9 canyons, 35 comptes rendus | écartée : une station de la côte sud, de l'autre côté du relief |
| GHCNh, aéroport `POI0000LPMA` | sans clé | idem | — | — | — | écartée : aucune valeur de pluie (années contrôlées) |
| SNIRH (`snirh.apambiente.pt`), dados.gov.pt | — | — | — | — | — | écartées : SNIRH refuse l'accès automatique (403), dados.gov.pt ne renvoie rien sur deux recherches |
| Direção Regional de Estatística (DREM) | — | — | mensuel | — | — | écartée : pas journalier (d'après la recherche, non appelée) |

### LREC en détail

- Liste des capteurs d'une station et d'une année : `POST …/index.php/mapas/obterSensoresPorEstacaoEAno`
  (`estacao_id`, `ano`) ; pluie = `sp`.
- Export : `POST …/index.php/mapas/obterDadosExportacao` (`estacao_id`, `sensor=sp`, `data_inicial`,
  `data_final` en `jj-mm-aaaa`, même année) → xlsx (date, heure, mm), ~0,7 Mo et 5 s par station-année.
  Une année finie le 31/12 s'arrête ce jour-là à l'heure courante de la demande.
- Pas de 10 minutes dans les années récentes, horaire dans les anciennes. Une année sans données
  répond par une erreur 500.
- Profondeur inégale : stations avec au moins 300 jours dans l'année : 6 en 2015, 16 en 2016, **5 en
  2020**, 22 en 2021, 42 à 49 depuis 2023. Complétude médiane depuis le premier jour : 82 %.
- Contrôles appliqués par le script : jour gardé à partir de 22 heures de valeurs ; jour écarté si une
  valeur dépasse 100 mm (pics à ~1000 mm dans les vieilles années) ; station P49 écartée (jusqu'à cinq
  fois ses voisines) ; 55 mois-stations muets retirés (0 mm alors qu'il pleut autour).
- Date contrôlée entre voisines : r médian 0,90 au même jour, 0,34 et 0,32 aux jours voisins.
- **Aucune coordonnée publiée** : la page ne place les stations que sur une image. Positions estimées
  par ajustement de cette image sur des lieux connus (erreur médiane 0,8 km, maximum 1,9 km), marquées
  `approximate` dans `rain_sites.json`. Une station de Porto Santo absente de l'image est laissée.

## Açores

| Source | Accès | Licence | Période | Retard | Couverture | Verdict |
|---|---|---|---|---|---|---|
| REDEHIDRO (Direção Regional do Ambiente), `redehidro.ambiente.azores.gov.pt`, 103 stations | site protégé par un défi Cloudflare (403) | non lue | non lue | non lu | stations annoncées à Flores | écartée : accès automatique refusé, non contourné. **À demander à la DRA** |
| IPMA, observations 24 h | sans clé | sans but lucratif, source citée | 24 h | 1 h | 15 stations ; 103/103 | écartée : pas d'historique |
| GHCNh, aéroport de Flores `POI0000LPFL` | sans clé | SYNOP IPMA | pluie 2015-2022 et depuis 04/2026 ; **presque rien en 2023, 2024, 2025** | ~5 jours | 1 station ; 35 canyons, 92 comptes rendus | écartée : le trou tombe sur la période des comptes rendus |

## Grèce

| Source | Accès | Licence | Période | Retard | Couverture | Verdict |
|---|---|---|---|---|---|---|
| **Direction des eaux de l'Administration décentralisée de Crète**, `data.apdkritis.gov.gr` | CSV sans clé | **CC BY 4.0** (citer « Διεύθυνση Υδάτων Αποκεντρωμένης Διοίκησης Κρήτης ») | 2015 → (9 stations sur 11), Agios Stefanos 2022 → | J-1 (fichier demi-horaire) | 10 stations ; Crète 32/39 · 115/125 | **retenue** |
| meteo.gr / Observatoire national d'Athènes (réseau NOANN) | meteosearch, 30 fichiers par jour | reproduction soumise à l'accord de l'Observatoire ; le site refuse les scripts (403) | — | — | non comptée | écartée. Seul réseau dense du continent : **permission à demander** si la Grèce compte |
| OpenHi.net, `system.openhi.net/api/` (Enhydris) | sans clé | CC BY-SA 4.0 | surtout récent | temps réel | continent : 15 stations vivantes mais 6/67 canyons · 6/130 | écartée : hors des zones de canyons |
| Hydroscope, `kyy.hydroscope.gr` | web | — | archives | — | une seule station avec des données 2025 | écartée |
| Service météo national (HNMS/EMY) | paquet R `emyweather` | — | 1975-2004 | — | — | écartée |
| data.gov.gr | jeton | — | — | — | — | non exploré au-delà de la page d'accueil |

Les stations « hydrologiques » de Crète donnent des hauteurs d'eau, des conductivités et des volumes
de barrage (sources, nappes, retenues), pas de débit de torrent.

## Baléares

| Source | Accès | Licence | Période | Retard | Couverture | Verdict |
|---|---|---|---|---|---|---|
| **AEMET** : miroir `huggingface.co/datasets/datania/aemet` (historique) + archive publique de la page d'observation (jours récents) | sans clé | « © AEMET. Autorizado el uso de la información y su reproducción citando a AEMET » | 2015 → (115 jours absents du miroir, comblés par OpenData) | J-1 | 19 stations, 18 vivantes ; 24/24 · 182/182 | **retenue** |
| AEMET OpenData (officiel) | clé gratuite par courriel (obtenue le 07/12) | idem | tout l'historique | climat J-4, observations horaires 12-24 h | idem | **utilisée pour combler le miroir** |
| Govern de les Illes Balears (DGRH) | — | — | — | — | — | rien trouvé : ni pluie ni débit des torrents publiés (recherche seulement) |
| GHCN-Daily | sans clé | — | oui | quelques jours | 1 station (Palma) ; 9/24 | écartée : redondante |
| Meteoclimatic, `meteoclimatic.net/feed/rss/ESIBA` | RSS | **CC BY-NC-ND 3.0** | instantané seulement | temps réel | 58 stations dans le flux | écartée : pas d'historique, pas de dérivés |

## Andalousie

| Source | Accès | Licence | Période | Retard | Couverture | Verdict |
|---|---|---|---|---|---|---|
| **RIA** (IFAPA), `juntadeandalucia.es/agriculturaypesca/ifapa/riaws/` | REST sans clé | CC BY 4.0 (fiche du portail ; d'anciens exports sont en CC BY-NC) | 2005 → demandé | J-1 vers 9 h 30 | 21 stations ; 31/35 · 50/56 | **retenue** |
| **AEMET** (ci-dessus) | sans clé | © AEMET | 2015 → | J-1 | 33 stations, 27 vivantes ; 34/35 · 56/56 | **retenue** |
| **SAIH Guadalquivir**, `chguadalquivir.es/saih/DatosHistoricos.aspx` | formulaire web (ASP.NET) piloté par le script, sans compte | reproduction autorisée en citant l'origine ; données « non contrôlées » | 2000 → | J-1 | 225 pluviomètres (30/35 canyons, 50/56 comptes rendus) ; 59 stations de débit (13/35 canyons, 10 comptes rendus à ≤ 20 km) | **retenue** |
| **Hidrosur**, `redhidrosurmedioambiente.es/saih/` (« datos a la carta ») | formulaire web, sans compte | pas de licence publiée ; **accord reçu tant que l'app est gratuite** (07/12) ; citer « Red Hidrosur, Junta de Andalucía » | 1997 → | J-1 | 160 pluviomètres (24/35 canyons, 49/56 comptes rendus) ; 36 stations de débit (20/35 canyons, 46 comptes rendus à ≤ 20 km) | **retenue** |
| SAIH Segura ; historique REDIAM | pages web | non lue (la page légale du Segura ne répond pas) | — | — | — | non instruites au-delà |

## Canaries

| Source | Accès | Licence | Période | Retard | Couverture | Verdict |
|---|---|---|---|---|---|---|
| **AEMET** | sans clé | © AEMET | 2015 → | J-1 | 77 stations dont 42 vivantes ; 48/48 (vivantes 45/48 · 33/42) | **retenue** |
| **Cabildo de Tenerife**, `datos.tenerife.es/api/meteo/latest/` | REST sans clé | CC BY | 2015 → (stations depuis 1996) | J-1 | 67 stations (66 à jour) ; 29/48 · 39/42 (Tenerife seule) | **retenue** |
| Système d'observation du Gouvernement des Canaries, El Hierro | — | — | El Hierro arrêté en 2023 | — | — | non appelés : AEMET suffit |

## Oman et Turquie

Rien de simple : aucune station GHCN-Daily à moins de 25 km, aucune source ouverte trouvée (recherche
rapide). Repli satellite seulement.

## Replis valables partout

| Source | Accès | Licence et conditions | Période | Retard | Verdict |
|---|---|---|---|---|---|
| Netatmo | compte et OAuth | usage non commercial seulement, licence révocable | non établie | temps réel | écartée (non testée : compte nécessaire) |
| Weather Underground | clé réservée aux propriétaires de station | — | — | — | écartée (d'après la documentation, non testée) |
| WOW (Met Office) | — | OGL | **fermé** (page vérifiée ; archive non publiée) | — | écartée |
| Meteoclimatic | RSS | CC BY-NC-ND 3.0 | aucune | temps réel | écartée |
| NOAA GSOD / ISD | sans clé | — | **arrêtés le 24/08/2025** | — | écartée |
| NOAA GHCNh (successeur) | sans clé | selon la source nationale | variable, trous | ~5 jours | à voir station par station |
| GPM IMERG Late (NASA) | **compte Earthdata** (le fichier renvoie vers la connexion) | données NASA libres | 2000 → | demi-horaire ~14 h ; le journalier du 05/12 était le dernier le 07/12 | seul candidat sérieux pour les Açores et la Grèce |
| CMORPH (NOAA) | sans clé (`ftp.cpc.ncep.noaa.gov/precip/CMORPH_RT`, CDR sur AWS) | domaine public | CDR depuis 1998 (jusqu'à 06/2026 au test), temps réel à part | ~20 h | repli sans compte, deux traitements différents entre historique et temps réel |
| OPERA (radar européen), `openradar-archive` + `api.meteogate.eu` | sans clé (200 requêtes/h) | CC BY 4.0 | 2012 → | 24 h glissantes ; archive à ~4 semaines | écartée, voir ci-dessous |

### Radar OPERA : testé, écarté

- Couverture : Baléares, Andalousie (partielle certaines années), Portugal continental. **Rien** sur la
  Crète, la Grèce, Madère, les Açores, les Canaries, Oman, la Turquie.
- Comparaison jour par jour avec de vrais pluviomètres (moyenne de 3 × 3 pixels de 2 km) :

| Pluviomètres | 2015 : corrélation · cumul radar / sol | 10/2025-03/2026 : corrélation · cumul radar / sol |
|---|---|---|
| Palma (GHCN) | 0,79 · 0,76 | 0,71 · 0,39 |
| 12 stations RIA | 0,75 · 0,40 | 0,83 · 0,49 |
| 10 à 12 SAIH Ebre | 0,73 · 0,59 | 0,78 · **0,15** |

La chronologie est bonne mais le cumul est biaisé, et le biais change d'une époque à l'autre : un
modèle apprendrait sur une pluie et serait servi avec une autre. Le script d'essai est hors dépôt
(`build/debit-model/opera/fetch_opera.py`) ; son téléchargement a été arrêté.

### Recommandation satellite / radar

1. **Pas de radar.**
2. **Pas de satellite maintenant.** Les sources au sol couvrent désormais les Baléares, la Crète,
   l'Andalousie, les Canaries et Madère. Le modèle a déjà une pluie sur grille
   (variables météo) : le satellite ajouterait une deuxième estimation, pas une mesure.
3. Si la passe v14 montre un gain net des pluviomètres, essayer **IMERG Late** hors ligne sur les
   Açores et la Grèce continentale (233 comptes rendus), en gardant le même produit à l'entraînement
   et au service. Il faut un compte Earthdata à ton nom. Le satellite voit mal la pluie de relief sur
   les petites îles : ne rien brancher côté serveur sans gain mesuré.

## Scripts et données

| Script (`scripts/debit_model/`) | Préfixe proposé | Dossier `build/debit-model/` | Jour | Contenu |
|---|---|---|---|---|
| `fetch_apd_crete.py` | `APDK_` | `apdkritis/` | civil, heure grecque | 11 stations, complétude médiane 99,6 % |
| `fetch_ria.py` | `RIA_` | `ria/` | civil | 98 stations, 99,6 % |
| `fetch_aemet.py` | `AEMET_` | `aemet/` | **07 h-07 h UTC** (récents : 06 h-06 h locales) | 281 stations, 95,6 % |
| `fetch_tenerife.py` | `TFE_` | `tenerife/` | civil | 68 stations (54 avec des données dès 2015), complétude médiane 100 % |
| `fetch_lrec.py` | `LREC_` | `lrec/` | civil | 67 stations, dont 66 avec au moins un an |
| `fetch_saih_guadalquivir.py` | `SAIHG_` | `saih-guadalquivir/` | civil | 225 pluviomètres, 59 stations de débit avec surface (`sites.json` + `series/`) |
| `fetch_hidrosur.py` | `HSUR_` | `hidrosur/` | civil | 160 pluviomètres, 36 stations de débit dont 32 avec surface |
| `fetch_aemet.py` (toutes provinces) | `AEMET_` | `aemet-es/` | idem `aemet/` | 920 pluviomètres, 811 actifs (remplace `aemet/`) |

À savoir avant de brancher :

- `meteoswiss.load_saih_series` coupe à `SAIH_MAX_DAY_MM = 400` : Anogia (Crète) a un vrai jour à
  426 mm en 2026.
- Crète : le CSV journalier du portail est **décalé d'un jour** (la ligne J contient la pluie de J-1,
  vérifié sur les demi-heures). Le script somme les demi-heures ; le serveur peut lire la fin du fichier
  (~12 Mo, requêtes `Range` acceptées). Les valeurs sont brutes.
- RIA : les stations sous serre (0 mm) sont écartées.
- AEMET : l'historique vient d'un miroir tiers, complété par la clé OpenData (`--env-file`, ligne
  `AEMETKEY=`) : plus aucun jour manquant depuis 2015. Jours comblés contrôlés contre SAIH
  Guadalquivir (21 paires à ≤ 5 km) : r 0,86 au même jour, cumuls à 104 %. En lecture quotidienne, la veille n'est complète qu'avec les valeurs horaires de la nuit, que
  l'archive ne garde qu'environ 24 h : lire en fin de matinée.
- Convention de date AEMET / RIA (3 voisins à ≤ 30 km, 269 paires) : r = 0,70 au même jour, 0,47 et
  0,21 aux jours voisins ; l'asymétrie est celle d'un jour 07-07 contre un jour civil.
- Tenerife : sur 12 380 jours-stations contrôlés, 21 donnent une pluie alors que la température
  manque (zéros possibles de station muette, 0,17 %). L'API laisse parfois une connexion pendante
  (délais courts et reprises dans le script). Date contrôlée contre AEMET : r = 0,74 au même jour,
  0,46 et 0,20 aux jours voisins.
- Les réseaux espagnols se recouvrent (RIA, AEMET, SAIH Guadalquivir et Hidrosur en Andalousie, Tenerife et
  AEMET, AEMET avec SAIH Ebre et Meteocat) : à compter
  comme deux réseaux dans la passe.
- Limiter ces réseaux aux canyons de leur pays (`EXTRA_RAIN_COUNTRY`) : « Grèce », « Espagne », « Portugal ».

### SAIH Guadalquivir en détail

- Une liste journalière couvre au plus 170 jours, 24 signaux à la fois ; environ 700 listes pour tout
  l'historique. Pluie du jour = somme des heures 00 à 23 (contrôlé), débit = moyenne du jour.
- Positions : la liste PDF des points (UTM 30). 6 pluviomètres récents n'y sont pas (P84 à P90).
- Surfaces de bassin : station CEDEX de la même rivière à moins de 2 km (53) ; les 6 autres calculées
  depuis le relief. Le calcul contredit le CEDEX de plus de moitié pour A22, A39, A41, A45, A51, A63 et
  A70 : valeur CEDEX gardée, à surveiller.
- Qualité : débits écartés au-delà de 3 m³/s/km² ou de cinq fois le 99,9e centile (pannes de capteur) ;
  138 mois-stations de pluie muets et la station B02 retirés. A44 reste douteuse de 2010 à 2013.
- Pluie contrôlée : r médian 0,89 entre voisines au même jour ; cumuls à 98 % de ceux d'AEMET à moins
  de 5 km (19 paires).
- Lecture quotidienne par le serveur : même formulaire, un bloc récent par lot de 24 signaux.

### Hidrosur en détail

- Une demande par an et par famille de capteurs couvre toutes les stations (une soixantaine de
  demandes pour tout l'historique).
- La colonne « Caudal Medio (m³/s) » du tableau journalier contient en réalité le **volume du jour en
  m³** (vérifié sur les valeurs horaires) : le script divise par 86 400.
- La pluie est **remplie de zéros** avant l'installation d'une station et pendant ses pannes : les
  suites de plus de 150 jours à zéro et les mois muets sont retirés.
- Pluie contrôlée : r médian 0,91 entre voisines au même jour ; cumuls à 96 % d'AEMET à moins de 5 km
  (29 paires).
- Surfaces de bassin (ni les fiches ni le CEDEX n'en donnent) : calculées sur le MNT Copernicus 90 m
  de deux façons, `gauge_areas.py` et `gauge_areas_burned.py` (rivières OSM gravées, station accrochée
  à sa rivière), puis relues station par station (table `RIVERS` du script). Contrôle de la méthode sur
  les 53 stations du Guadalquivir : erreur médiane 4 %, 79 % à moins de 20 %, 94 % à moins d'un facteur
  2. Benamargosa et Albahacar ne reposent que sur un des deux calculs.
- Sans surface : Canal de Paredones (canal), Jerez (zone à marée, trois fois le débit de l'amont),
  Malagón (débit impossible pour son bassin), Álamo (aucun cours d'eau correspondant).
- Séries à surveiller : Oraque (débit moyen très élevé), Almegíjar (presque nul).

### AEMET sur toute l'Espagne

Relancé avec toutes les provinces (`--provinces`, dossier `aemet-es/`) : 920 pluviomètres, 811 actifs.
4 411 des 4 775 comptes rendus espagnols en ont un à moins de 25 km (2 086 à moins de 10 km). Les
115 jours absents du miroir sont comblés par OpenData.

## À faire par toi

1. Facultatif : demander au LREC (lrec@madeira.gov.pt) les coordonnées exactes des stations.
2. Écrire à la DRA des Açores pour REDEHIDRO. Si elle refuse : archiver dès maintenant le flux 24 h de
   l'IPMA (côté serveur) pour avoir un historique des Açores dans un à deux ans.
