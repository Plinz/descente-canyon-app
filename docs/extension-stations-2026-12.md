# Extension des stations de débit et des pluviomètres (décembre 2026)

Suivi de travail : où on en est, ce qui reste, comment reprendre. Tenu à jour à chaque étape.
Contexte technique : `docs/debit-prediction-model.md` (v10 Hub'Eau, v11 SAIH Ebro, v12 pluviomètres SAIH).

## Point de départ (05/12/2026)

Comptes rendus depuis 2023 du jeu v12a (36 265) :

| Pays | Comptes rendus | Station de débit liée | Pluviomètre à moins de 25 km |
|---|---|---|---|
| France | 24 807 | 23 % | 100 % |
| Espagne | 4 775 | 73 % | 91 % |
| Suisse | 2 786 | 0 % | 100 % |
| Italie | 2 772 | 0 % | 54 % |
| Portugal (Madère, Açores) | 475 | 0 % | 0 % |
| Grèce | 255 | 0 % | 0 % |
| Autriche + Slovénie | 189 | 0 % | ~10 % |

## Plan décidé (utilisateur, 05/12/2026 : « fait cela »)

Chaque lot suit le même chemin que v11 (SAIH Ebro) : récupération de l'historique, liaison sur le
réseau OSM, test comparatif apparié (walk-forward contre la version servie), adoption seulement si
le gain est net, puis lecteur serveur, export, crédit de la source dans l'app, doc.

| Lot | Contenu | Statut |
|---|---|---|
| 1 | France : rapport de surface station/canyon élargi (≤ 20 → ≤ 2000, règle espagnole) + La Réunion (Hub'Eau, extrait OSM manquant) | **gain net, adopté** (06/12) : −1,26 % RPS sur les canyons changés, −6,6 % à La Réunion |
| 2 | Suisse : stations fédérales BAFU (open data, GraphQL) | **gain net, adopté** (06/12) : −1,45 % RPS sur les 208 canyons suisses (estimation du jour) |
| 3 | Catalogne (bassins internes) : débits ACA (+ pluie Meteocat XEMA plus tard) | **neutre, non adopté pour le modèle** (06/12) : −0,2 % du jour, +1,6 % à J+1/J+2 sur 296 lignes, intervalles larges ; à retester quand il y aura plus de comptes rendus catalans |
| 4 | Italie : pluviomètres régionaux (Piémont d'abord, puis Lombardie, Ligurie…) puis stations | **Piémont adopté pour les canyons italiens (v13, 07/12)** ; Lombardie en cours ; Ligurie à faire |
| — | Faible priorité, non lancés : Autriche (GeoSphere), Slovénie (ARSO), Madère/Açores (IPMA, pas d'historique), Baléares/Canaries/Andalousie (AEMET : 4 jours de retard), Grèce (rien), EFAS/GloFAS (modélisé, redondant) | — |

## Sources repérées

- **Hub'Eau** (France + DOM) : déjà utilisé. La Réunion : 54 stations en service (`code_departement=974`).
- **BAFU** (Suisse) : `POST https://data.bafu.admin.ch/api` (GraphQL anonyme, Hasura) :
  `water { observations { stations(...) { no name riverName latitude longitude status coverageFrom coverageTo } } }`,
  `data_1day_mean`, `data_1hour_mean`, `data_live` (12 h glissantes, 9-19 min de retard), 10 000
  lignes max par requête (rejet au-delà, découper par dates). Licence « free use » opendata.swiss.
  253 stations actives (`status = Aufgebaut`), aucune surface de bassin dans l'API. Les pages de
  doc renvoient 403 (CloudFront) après quelques requêtes.
- **ACA** (Catalogne) : Socrata `analisi.transparenciacatalunya.cat` : `hprm-xuw7` débits temps réel,
  `mmzz-keb8` 1996-2009, `9evs-b5nk` 2010-2019, `2bwe-vgpr` hauteurs ; pluie Meteocat XEMA
  journalière `7bvh-jvq2` (jusqu'à la veille).
- **Lombardie** : Socrata `dati.lombardia.it`, capteurs `nf78-nj6b` (254 pluviomètres, 80 hauteurs d'eau).
- **Piémont** : ArcGIS `webgis.arpa.piemonte.it` (hauteurs temps réel ; service historique des débits en erreur le 05/12).
- **Haut-Adige** : API `daten.buergernetz.bz.it/services/meteo/v1` déplacée (404, voir la doc data.civis.bz.it).
- **GeoSphere Autriche** : `dataset.api.hub.geosphere.at/v1/station/historical/klima-v2-1d` (CC BY 4.0).
- **ARSO** : `https://www.arso.gov.si/xml/vode/hidro_podatki_zadnji.xml` (193 stations, 155 avec débit, temps réel seul).
- **IPMA** : `api.ipma.pt/open-data/observation/meteorology/stations/observations.json` (24 h seulement ; 21 stations à Madère, 28 aux Açores).

## Journal

### Lot 1 : France élargie + La Réunion

Essai de liaison (05/12, hors dépôt) avec `link_river_gauges.py --max-ratio` :

| Rapport max | Canyons liés | Comptes rendus FR couverts |
|---|---|---|
| ≤ 20 (v10-v12) | 317 | 24 % |
| ≤ 100 | 661 | 45 % |
| ≤ 2000 | 1 130 | 69 % |

Accord station/comptes rendus (canyons avec ≥ 30 comptes rendus), AUC médiane GROS+ par tranche :
0-20 : 0,91 ; 20-100 : 0,89 ; 100-500 : 0,85 ; > 500 : 0,84 (rho 0,53 → 0,30).
224 stations liées sans série téléchargée : téléchargées (`build/debit-model/hubeau-fetch-1205.log`).

Liaison du lot 1 (`build/debit-model/river-gauges/links-v13a.json`, `--max-ratio 2000`, BAFU exclu) :
1 226 canyons Hub'Eau liés (317 avant), dont 40 à La Réunion (extrait OSM
`build/debit-model/osm-rivers/reunion-waterways.gpkg`). Les canyons frontaliers (« France , Espagne »,
« France , Suisse ») sont maintenant liés eux aussi (règle `country_of`). Jeu de test
`build/debit-model/dataset-v13a` = v12a avec les colonnes `rg*` recalculées seules
(`build/debit-model/river-gauges/add_links.py`) : station connue sur 51,7 % des lignes. Test :
`build/debit-model/walkforward-v13a` contre `walkforward-v12a`, comparaison avec
`build/debit-model/river-gauges/compare_links.py`.

Résultat (06/12, `compare_links.py walkforward-v12a walkforward-v13a links.json links-v13a.json
reunion=group-reunion.json`, écart de RPS, intervalle bootstrap par canyon à 95 %) :

| Groupe | Lignes test | Estimation du jour (mélange) | Horizon J+1/J+2 (mélange) |
|---|---|---|---|
| tous | 36 265 | −0,42 % [−0,7 ; −0,1] | −0,47 % [−0,8 ; −0,2] |
| canyons changés | 12 527 | −1,26 % [−1,9 ; −0,5] | −1,00 % [−1,6 ; −0,4] |
| nouveaux liens | 12 239 | −1,25 % [−2,0 ; −0,6] | −1,00 % [−1,6 ; −0,4] |
| La Réunion | 246 | −6,63 % [−12,2 ; −1,2] | −2,88 % [−7,7 ; +0,9] |
| autres canyons | 23 738 | −0,01 % [−0,3 ; +0,3] | −0,22 % [−0,5 ; +0,1] |

Gain réel et sans perte ailleurs ; AUC GROS+ 0,9185 → 0,9195. Rappel GROS+ global 0,665 → 0,634
mais F1 inchangé (0,616 → 0,617) : le modèle signale moins de faux GROS. **Adopté** ; la suite
(lots 2, 3, 4) part de ces liens.

### Lot 2 : Suisse (BAFU)

- `scripts/debit_model/fetch_bafu.py` : 253 stations en service, 210 avec une série de débit
  journalier (depuis 2000, ~27 ans médian), surfaces CAMELS-CH (Zenodo 15025258, CC BY 4.0,
  `build/debit-model/bafu/camels/`) pour 185 ; 17 autres calculées par `gauge_areas.py`, 8 écartées.
  Les jours BAFU sont des jours locaux suisses (horodatés à 23:00 ou 22:00 UTC la veille).
- Extrait OSM `build/debit-model/osm-rivers/suisse-waterways.gpkg` (Geofabrik switzerland, PBF dans
  `build/debit-model/osm-rivers/pbf/`).
- Liaison `links-v13b.json` (lot 1 + BAFU, rapport ≤ 2000) : 208 canyons suisses, 2 147 des 2 800
  comptes rendus suisses depuis 2023 (77 %) ; accord (≥ 30 comptes rendus, 58 canyons) rho médian
  0,44, AUC 0,80. Ticino à Bellinzona porte à lui seul une grande partie des canyons tessinois.
- Serveur : `server/dcserver/predictions/bafu.py` (client GraphQL POST, `http_post_json`) +
  `RiverGauges._bafu` (moyennes journalières depuis la dernière gardée, max 40 jours ; valeurs
  live 12 h ; moyennes horaires depuis minuit local d'hier : valeur 24 h avant et moyenne d'hier en
  attendant la journalière, ≥ 18 h) ; `Sources.post_json` ; tests
  `test_bafu_gauges_are_read_from_the_graphql_api`, `test_bafu_failures_...` (verts).
- Publication : les sources autres que Hub'Eau et SAIH vont sous la clé `flowGauge` (les apps
  ≤ 3.5.x attribueraient la station à Hub'Eau ou au SAIH). L'app doit lire
  `flowGauge ?: riverGauge ?: gauge` et créditer BAFU : **à faire côté app**.
- Export : `export_river_gauges.py` connaît `bafu` (provider, crédit OFEV/BAFU + CAMELS-CH).

### Surfaces de bassin calculées (`scripts/debit_model/gauge_areas.py`)

Pour les fournisseurs sans surface (ACA, une partie de la BAFU, l'Italie) : MNT Copernicus GLO-90
(AWS open data), WhiteboxTools (breach + D8, aire drainée), station accrochée à la cellule d'aire
maximale à moins de 300 m. Vérifié sur 198 stations BAFU (coordonnées BAFU précises, surfaces
CAMELS-CH) : erreur médiane 3 %, 72 % à moins de 20 %, 82 % à moins d'un facteur 2. L'accrochage
guidé par la rivière OSM fait moins bien (MNT à 90 m décalé). Garde-fou `--fill` : surface écartée
si le débit moyen par km² s'écarte de plus d'un facteur 3 de la médiane des stations à surface
connue. HydroRIVERS (surface amont par tronçon) n'a pas pu être téléchargé (403) ; MERIT Hydro
n'est pas présent localement.

### Lot 3 : Catalogne (ACA)

- `scripts/debit_model/fetch_aca.py` : jeu Socrata `hprm-xuw7` (débit journalier « Cabal riu »
  depuis 2000 jusqu'à la veille, un seul jeu) : 88 stations, 574 186 lignes. Positions UTM 31N.
  Aucune surface : `gauge_areas.py --fill` (région Catalogne, `build/debit-model/gauge-areas/catalonia`) :
  80 surfaces (Llobregat à Sant Joan Despí 4 911 km² calculés, ~4 950 réels), 8 écartées
  (surfaces minuscules d'Olot/Daró, Gurri et Ter tombés sur la même cellule…). Erreur connue
  restante : Osor à Anglès (2 006 km², accroché au Ter ; le vrai ~ 90 km²).
- Corrections de `gauge_areas.py` en route : la mer (0 m dans GLO-90) est mise en « pas de donnée »
  (sinon le creusement des dépressions dure des heures) ; « coupé par le bord » = la cellule est sur
  le chemin D8 descendant d'une cellule du bord (l'ancienne règle, « surface proche du plus grand
  bassin du bord », marquait à tort 28 stations catalanes) ; garde-fou du débit spécifique élargi
  à un facteur 10 (en Catalogne il va de 0,4 à 28 l/s/km² entre la côte et les Pyrénées).
- Liaison `links-v13c.json` (lots 1 + 2 + 3) : 36 canyons catalans sur l'ACA (296 comptes rendus
  depuis 2023 ; Llobregat d'Empordà, Sant Aniol, Núria…). Lecteur serveur `RiverGauges._aca`
  (un appel Socrata, jours depuis le dernier gardé, max 40 ; pas de valeur dans la journée : l'app
  montre la moyenne d'hier) + test. L'export garde la `variable` ACA de chaque station.
- Jeu de test des lots 2 + 3 : `build/debit-model/dataset-v13c` (v12a + `rg*` des liens v13c) ;
  à comparer à `walkforward-v13a` avec `compare_links.py ... group-bafu.json group-aca.json`
  (fichiers de groupes dans `build/debit-model/river-gauges/`).

### Lot 4 : Italie

- Piémont (ARPA Piemonte, open data) : API historique `https://utility.arpa.piemonte.it/meteoidro/`
  (schéma OpenAPI : `/schema/`) : `dati_giornalieri_meteo` (pluie `ptot`, jusqu'à J-2),
  `dati_giornalieri_idro` (débit `portatamedia`), `stazione_meteorologica` / `stazione_idrologica`
  (positions, `superficie_bacino` parfois). Temps réel : `https://utility.arpa.piemonte.it/api_realtime/`
  (`data_pie` : valeurs horaires des 3 derniers jours, `cum_rain_1h` ; `pie_anag` : registre ; le point
  est `PIE-<codice_istat_comune>-<progr_punto_com>`). Script `scripts/debit_model/fetch_arpa_piemonte.py`
  (sortie `build/debit-model/arpap/`, formats du SAIH).
- Pluie : 287 pluviomètres en service (281 à jour en décembre 2026), depuis 2005. Convention de
  date vérifiée le 06/12 : corrélation avec les 3 pluviomètres Météo-France/MeteoSwiss voisins
  (≤ 30 km, 331 paires), médiane r = 0,62 au même jour contre 0,39 (veille) et 0,14 (lendemain) :
  `ptot` du jour J = jour local J, comme le SAIH. Rien à décaler.
- Débits : `stazione_idrologica` (160 stations) donne `data_fine` = 31/12/2025 et
  `dati_giornalieri_idro` n'a aucune ligne après 2025 : seul l'historique validé de l'année
  précédente est publié. Le filtre `--active-since 2026-06-01` les a donc toutes écartées
  (« 0 river gauges »). Pour s'en servir, il faudrait le temps réel (`data_pie`) en service et
  `--active-since 2025-12-01` pour l'entraînement : remis à plus tard.
- Test de la pluie (06/12) : `dataset-v13d` (liens v13c + pluie ARPAP, cache de pluie
  `rain_stations_fr_ch_es_it.pkl`) contre `dataset-v13d0` (mêmes liens, `--arpap-rain-dir none`) ;
  les deux reconstruits en entier pour une comparaison appariée. Enchaînement détaché
  `build/debit-model/chain-v13d.sh` (log `chain-v13d.log`) : attend la fin de `walkforward-v13c` et
  des deux constructions, puis lance `walkforward-v13d0` puis `walkforward-v13d`. Comparaison :
  `compare_links.py walkforward-v13d0 walkforward-v13d links-v13c.json links-v13c.json` avec un
  groupe des canyons italiens et frontaliers.
- Lombardie : Socrata `647i-nhxk` (valeurs 10 min depuis le 30/05/2023, 58 M lignes), capteurs `nf78-nj6b`.
  Vérifié le 06/12 au soir : `647i-nhxk` va du 30/05/2023 00:10 jusqu'à l'heure en cours (mis à
  jour en continu : utilisable aussi en service) ; `nf78-nj6b` liste 325 capteurs « Precipitazione »
  (`datastart` jusqu'à 2006, `storico = S` = fermé) et 35 « Portata fiume ». L'historique avant
  mi-2023 est à chercher dans les jeux annuels du portail (non encore repérés). Prochaine étape :
  `fetch_arpa_lombardia.py` (pluie journalière, jour local, depuis 2023 au moins), puis test comme
  le Piémont. Ligurie (ARPAL/OMIRL) : voir la section « Ligurie ».

### Résultat des lots 2 + 3 (06/12)

`compare_links.py walkforward-v13a walkforward-v13c links-v13a.json links-v13c.json
bafu=group-bafu.json aca=group-aca.json` (écart de RPS du mélange, intervalle bootstrap 95 %) :

| Groupe | Lignes test | Estimation du jour | Horizon J+1/J+2 |
|---|---|---|---|
| tous | 36 265 | −0,17 % [−0,4 ; 0,0] | −0,07 % [−0,3 ; +0,1] |
| Suisse (BAFU) | 2 147 | −1,45 % [−2,8 ; −0,1] | −1,16 % [−2,4 ; +0,1] |
| Catalogne (ACA) | 296 | −0,21 % [−3,1 ; +1,9] | +1,55 % [−2,3 ; +4,6] |
| autres canyons | 33 822 | −0,10 % [−0,3 ; +0,1] | −0,03 % [−0,2 ; +0,2] |

Rappel GROS+ global 0,634 → 0,658, F1 0,617 → 0,619. Décision : BAFU adopté. ACA pas de gain
visible (trop peu de comptes rendus catalans depuis 2023) : liens ACA retirés de la version finale
(`link_river_gauges.py` sans `--aca-*`, ou filtrer `provider == "aca"`), code gardé pour un
nouvel essai. Le test de la pluie du Piémont part des liens v13c (avec ACA) des deux côtés : la
comparaison reste appariée.

### Autres lots possibles (bilan du 06/12)

Couverture des comptes rendus depuis 2023 avec une station sur leur rivière (liens v13c sans ACA) :
65,8 % (25 % avant le chantier). France 73 %, Espagne 73 %, Suisse 77 %, Italie 0 %.
Ce qui reste, par ordre de comptes rendus non couverts :

- **France sans station (≈ 4 100 comptes rendus)** : pas de station en aval dans les limites (lac
  sur le trajet : Angon ; Rhône trop grand : Rhéby ; Vercors : Colombière, Malin, Lavures…).
  Essai chiffré d'une « station voisine » (autre rivière, ≤ 500 km², encore active) : 6 % à 10 km,
  15 % à 20 km, 25 % à 30 km de ces comptes rendus. Gain incertain : à tester seulement après
  l'Italie.
- **France, station liée sans série (≈ 2 500)** : Hub'Eau ne publie pas de `QmnJ` pour certaines
  stations (Isère à Beaumont-Monteux et Romans, canal du Furon, Bienne à Chancia…), ou la station
  s'est arrêtée (Artigue : août 2025). Piste : garder côté serveur les moyennes journalières
  calculées depuis le temps réel (déjà fait pour la veille) pour se constituer un historique ;
  utilisable pour l'entraînement dans un an au plus tôt.
- **Italie (2 772)** : Piémont 899 (pluie en test, débits à reprendre avec le temps réel), Ligurie
  587, Lombardie 326, Frioul 286, Val d'Aoste 164, Vénétie 155, Sardaigne 149, Trentin-Haut-Adige
  131. Après le Piémont : Ligurie (ARPAL/OMIRL) puis Lombardie (Socrata, 10 min depuis 2023).
- **Catalogne (399)** : ACA relié mais neutre ; la pluie Meteocat (XEMA, J-1) reste à essayer.
- **Madère (338) et Açores (103)** : IPMA sans historique ; rien à faire tant qu'il n'y en a pas.
- **Baléares (182), Crète (125), Autriche (138), Slovénie (51)** : petits volumes, faible priorité.

### Nettoyage du 06/12

- Serveur : `river_gauges.py` ne garde que le stockage et l'appel des réseaux ; un module par
  réseau (`hubeau.py`, `saih.py` → `refresh_gauges`, `bafu.py` → `refresh`, `aca.py`), méthodes
  communes `stations_of`, `start_days`, `put_daily`, `put_provisional_daily`, `put_latest`,
  `with_value`, `read_days`/`mark_read`. `days.py` remplace cinq copies de `epoch_day`. Les 208
  tests du serveur passent.
- Scripts : `http_json.get_json` remplace les fonctions de téléchargement de `fetch_hubeau`,
  `fetch_bafu`, `fetch_aca`, `fetch_arpa_piemonte` ; imports inutilisés retirés ; README du
  pipeline et du serveur à jour.
- Laissé pour plus tard : `meteoswiss.py` porte aussi les pluviomètres SAIH et ARPAP (à sortir
  dans un `rain_network.py` quand aucun entraînement ne tourne).

### Résultat de la pluie du Piémont (07/12)

`compare_links.py walkforward-v13d0 walkforward-v13d links-v13c.json links-v13c.json
italie=group-arpap-it.json voisins=group-arpap-other.json` (canyons à ≤ 25 km d'un pluviomètre ARPAP :
175 italiens, 219 français et suisses) :

| Groupe | Lignes test | Estimation du jour (mélange) | Arbres seuls | Horizon J+1/J+2 |
|---|---|---|---|---|
| canyons italiens | 1 631 | −3,29 % [−6,0 ; −1,3] | −4,76 % [−7,5 ; −2,0] | −2,04 % [−4,4 ; +0,5] |
| voisins FR/CH | 2 290 | +0,51 % [−0,2 ; +1,2] | +1,42 % [+0,1 ; +2,8] | +0,11 % |
| tous | 36 265 | +0,09 % | +0,17 % | −0,11 % |

Les canyons français et suisses ont déjà leurs pluviomètres : l'ARPAP ne leur apporte rien, voire
dégrade un peu. Décision : `meteoswiss.EXTRA_RAIN_COUNTRY` réserve un réseau ajouté aux canyons de
son pays (`pays` du catalogue contenant « Italie »).

Temps réel (07/12) : l'historique validé (`ptot`) s'arrête à J-4 ; le flux temps réel `data_pie`
(registre `pie_anag`, `station_code`) couvre les 3 derniers jours, valeurs horaires `cum_rain_1h`
en heure locale. 58 des 287 pluviomètres n'y sont pas : `fetch_arpa_piemonte.py` ne garde que les
229 du flux (le modèle n'apprend pas avec des stations que le serveur n'aura jamais). Convention
horaire retenue : une valeur horodatée 01:00 = la pluie de 00:00 à 01:00. **À vérifier** quand les
`ptot` du 04 au 06/12 seront publiés (vers le 10/12) : copie du flux du 07/12 au matin dans
`build/debit-model/arpap/realtime-2026-12-07.json` (`rows` + `anag`) ; comparer la somme des heures
01..24 (et 00..23) de chaque jour aux `ptot`.

Serveur : `dcserver/predictions/arpap_rain.py` (`ArpapRain` : flux temps réel puis `ptot` validés,
`daily()` comme le SAIH) + `tests/test_predictions_arpap_rain.py` ; `gauges.rain_for` lit les réseaux
« jour local » (`SAIH_`, `ARPAP_`) par une seule fonction (`job._local_day_rain`) ; asset écrit par
`export_saih_rain.py` (`arpap_rain.json`, avec `stationCode`). README serveur à jour.

Candidat final `v13e` (`build/debit-model/chain-v13e.sh`) : liens v13c sans ACA (`links-v13e.json`)
+ pluie ARPAP (229 pluviomètres, canyons italiens), jeu `dataset-v13e`, test `walkforward-v13e` à
comparer à `walkforward-v12a` (gain global) et par groupes (Réunion, Suisse, Italie).

### Ligurie (ARPAL / OMIRL), source trouvée le 07/12

Récupération seule : aucun entraînement, rien de branché dans `meteoswiss.py`, `build_dataset.py`
ou le serveur.

**Sources** (publiques, sans clé ; **licence et conditions de réutilisation non vérifiées**) :

- Temps réel, OMIRL : `https://omirl.regione.liguria.it/Omirl/rest/stations/Pluvio` (JSON : code,
  position, dernière valeur ; 199 pluviomètres) et `charts/<code>/Pluvio` (horaire, 3 jours),
  `Pluvio7` (horaire, 7 jours), `Pluvio30` (journalier, 30 jours), en XML, horodatages epoch UTC.
- Historique, banque de données ARPAL : `https://ambientepub.regione.liguria.it/SiraQualMeteo/script/`
  (vieux formulaires ASP). Une extraction = identifiant de demande (`PubAccessoDatiMeteo12.asp`),
  station rattachée (POST), `PubAccessoDatiMeteoPost.asp`, puis le fichier texte lié. Pluie
  journalière (`PRECPBIWC1`, `Frequenza=GG`) jusqu'à la veille. Le formulaire limite une demande à
  une année civile, le serveur non : une extraction par station suffit. `ListaStazioni.asp` donne
  les codes, qui sont ceux d'OMIRL. Les noms ne sont pas uniques (stations remplacées) : raccorder
  par code.

**Script** : `scripts/debit_model/fetch_arpal_liguria.py`, sortie `build/debit-model/arpal/`
(log `build/debit-model/arpal-fetch.log`). Téléchargement du 07/12 terminé, ~10 min.

- 173 pluviomètres gardés : ceux du flux temps réel connus de l'archive sous le même code. Les 26
  autres du flux sont surtout en Lunigiana (Toscane), sans historique ici.
- 1,09 million de jours. 98 séries commencent en 2005, 151 au plus tard au 01/01/2015 ; 171 ont au
  moins un an depuis 2015 ; complétude médiane depuis 2015 : 99,5 % (10e centile 97,8 %).
- Dernier jour : le 06/12 pour 162, le 05/12 pour 8, plus ancien pour 3 (05/11, 04/11 et 05/04),
  bien que le flux temps réel les donne à jour.
- Les stations remplacées (anciens codes en `…0`) ne sont pas raccordées aux nouvelles.

**Convention de date : jour UTC (00-24 UTC)**, soit de 01:00 à 01:00 heure locale en hiver et de
02:00 à 02:00 en été. Ni le jour local exact, ni 06-06.

- Les heures de l'archive sont en UTC : égalité de toutes les heures pluvieuses avec les
  horodatages OMIRL (3 stations), et pas de trou au passage à l'heure d'été.
- La valeur journalière de l'archive correspond à la somme des heures 00-24 de la même date
  (Dolcedo 2025 : 112 jours pluvieux sur 120 ; aucun autre décalage ne dépasse 87).
- `Pluvio30` : la valeur horodatée J+1 00:00 UTC est le jour J UTC (100 jours sur 100, 5 stations,
  contre la somme des heures de l'archive).
- Corrélation avec les voisins (méthode du Piémont, ≤ 30 km, 3 voisins, depuis 2015) :

| Voisins | Paires | r veille | r même jour | r lendemain |
|---|---|---|---|---|
| ARPA Piemonte (jour local) | 337 (123 pluviomètres) | 0,20 | **0,74** | 0,23 |
| Météo-France 06 (06-06 UTC) | 63 (22 pluviomètres) | 0,34 | **0,74** | 0,12 |

  Le même jour est le meilleur pour les 400 paires. L'asymétrie face à Météo-France est celle
  attendue d'une série 00-24 contre une série 06-06. Rien à décaler.

**Limites à connaître avant de brancher**

- La valeur journalière de l'archive est parfois un peu inférieure au cumul OMIRL (35 stations,
  30 jours : 434 jours pluvieux égaux sur 539, 508 à 1 mm près, écart maximal 10 mm ; l'archive
  n'est jamais au-dessus). L'archive horaire, elle, colle à OMIRL ; la cause n'est pas établie
  (agrégat journalier peut-être calculé avant des données tardives).
- Pour un jour local exact, il faudrait sommer l'extraction horaire (une demande par station et par
  an). Sur 5 stations en 2025, jour UTC et jour local diffèrent de 0,7 à 2,7 mm en moyenne par jour
  pluvieux, de plus de 5 mm pour 4 à 22 % de ces jours. Le serveur pouvant lire `Pluvio30` au même
  découpage que l'historique, le jour UTC a été gardé.
- Aucun seuil de complétude : la banque ne dit pas combien d'heures portent un jour (jamais moins
  de 21 sur les 5 stations-années contrôlées).
- Pluies extrêmes réelles : 18 jours au-dessus de 400 mm (maximum 882,8). Le script garde jusqu'à
  1 000 mm ; la coupe à 400 mm de `meteoswiss.load_saih_series` est remplacée (voir « Pluies
  extrêmes et jours manquants »).
- Pour brancher : préfixe `ARPAL_` dans `meteoswiss.EXTRA_RAIN` et `EXTRA_RAIN_COUNTRY` (Italie),
  puis test apparié comme le Piémont, et un lecteur serveur OMIRL.

### Version 13 (07/12)

Test final `walkforward-v13e` contre `walkforward-v12a` : −0,58 % [−0,9 ; −0,2] sur tous les
canyons (J0), −1,32 % sur les canyons dont la station change, −6,4 % à La Réunion, −2,3 % sur les
canyons italiens proches du Piémont ; détail dans la section v13 de `docs/debit-prediction-model.md`.
Adoptée : `links.json` = `links-v13e.json` (l'ancien gardé en `links-v12.json`), modèles finals
`build/debit-model/final-v13`, assets exportés (`export_app_assets.py --dataset-dir dataset-v13e
--final-dir final-v13 --walkforward-dir walkforward-v13e`, `export_river_gauges.py --dataset-dir
dataset-v13e`, `export_saih_rain.py` → `arpap_rain.json`, 107 pluviomètres). Checks app et serveur
passés. Mise en service : `update.sh` sur le VPS (le serveur lit les nouveaux assets ; aucune clé
à ajouter, BAFU et ARPA Piemonte sont ouverts).

Lombardie (07/12, en cours) : `fetch_arpa_lombardia.py` (254 pluviomètres en service, 10 min depuis
2011 en trois jeux Socrata `2kar-pnuk`, `pstb-pga6`, `647i-nhxk`, cumuls journaliers calculés par
l'API), préfixe `ARPALOM_` enregistré (`meteoswiss.EXTRA_RAIN`, `features.AUTOMATIC_RAIN_PREFIXES`
partagé par `meteofrance`/`runtime_inputs`), `build_dataset.py --extra-rain ARPAP,ARPALOM` (ou
`none`). Prochaine étape : convention horaire (heure solaire UTC+1 ?) par corrélation, puis test
v13e contre v13f (même chose + Lombardie, nouveau `--rain-cache`), puis lecteur serveur.

### Pluies extrêmes et jours manquants (07/12)

Deux défauts qui pouvaient faire sous-estimer un gros débit, corrigés avant la passe complète.

- **Jours au-dessus de 400 mm** : ils étaient tous écartés. Un tel jour est maintenant gardé si l'un
  des 5 pluviomètres les plus proches du réseau a mesuré 120 mm le même jour, la veille ou le
  lendemain (plafond 1 000 mm). Règle dans `meteoswiss._saih_quality` et, pour le Piémont et l'Èbre,
  dans `server/dcserver/predictions/rain_limits.py` (appliquée à la lecture). Vérifié sur les
  données : 29 jours rendus (Ligurie 18, Piémont 6, Frioul 2, Vénétie 1, Sardaigne 1, AEMET 1),
  aucun jour écarté en plus. Le dernier (Grazalema, 04/02/2026, 441 mm, voisin à 139 mm) a fixé le
  seuil à 120 mm, au lieu de 200 mm d'abord (les pannes ont au plus 89 mm autour d'elles).
  Lombardie et AEMET coupaient dès le téléchargement : retéléchargés (ancien AEMET dans
  `build/debit-model/aemet-capped400`).
- **Jours manquants** : à partir de J-2, un jour sans mesure comptait pour 0 mm dans les cumuls
  (`meteofrance._filled`). Il prend maintenant la moyenne des pluviomètres voisins du canyon,
  pondérée par la distance ; 0 seulement si aucun n'a ce jour. Le pluviomètre doit toujours avoir
  J-1. Le serveur utilise le même code.
- **Mise en service** : le remplissage change les entrées du modèle. Il part avec la version 14 (au
  07/12 il n'est pas commité : `scripts/debit_model/meteofrance.py` modifié dans le dépôt local) ; les
  vecteurs de référence v13 (`golden_vectors.json`) ne passent plus avec lui, c'est attendu jusqu'à
  l'export v14. La règle des 400 mm côté serveur ne dépend pas du modèle.

### Passe complète (décidée le 07/12 par l'utilisateur)

Plutôt qu'un test par région : récupérer d'un coup toutes les sources restantes (pluie et débits,
pour tous les canyons de la base), puis **un seul jeu `dataset-v14`, un seul walk-forward contre
`walkforward-v13e`**, lu par groupes disjoints (une région = un groupe, plus ses voisins d'autres
pays pour voir une éventuelle gêne, comme l'ARPAP chez les canyons français). Un réseau dont le
groupe se dégrade est retiré avant l'entraînement final ; les lecteurs serveur ne sont écrits que
pour les réseaux gardés.

Récupération en parallèle (sessions séparées, notes de chacune dans
`docs/extension-stations-2026-12-<lot>.md` pour éviter les conflits) :

| Lot | Sources | Préfixes / dossiers |
|---|---|---|
| A | Italie nord-est et Alpes : Frioul-Vénétie julienne, Vénétie, Trentin, Haut-Adige, Val d'Aoste (pluie) | `FVG_`, `ARPAV_`, `TN_`, `BZ_`, `VDA_` |
| B | Sardaigne, Catalogne (Meteocat XEMA), Autriche (GeoSphere), Slovénie (ARSO) (pluie) | `SAR_`, `XEMA_`, `GSA_`, `ARSO_` |
| C | Débits : Lombardie (35 capteurs), Piémont (temps réel + historique), Autriche, Slovénie | dossiers comme `bafu/` |
| — | Déjà récupérés : Lombardie (`ARPALOM_`), Ligurie (`ARPAL_`, jour UTC) | branchés |

### Résultat de la passe complète (07/12, `walkforward-v14` contre `walkforward-v13e`)

13 réseaux de pluie ajoutés aux 3 d'Italie, débits de Lombardie, Piémont, Slovénie, Guadalquivir et
Hidrosur (1 610 → 1 790 canyons liés, anciennes liaisons identiques), remplissage des jours manquants.
6 519 pluviomètres. Écart de RPS du modèle servi (négatif = mieux), J0 / J+1 :

| Groupe | Comptes rendus testés | J0 | J+1 |
|---|---|---|---|
| Tous | 36 265 | **−0,42 %** [−0,7 ; −0,2] | **−0,40 %** [−0,7 ; −0,2] |
| Italie | 2 772 | −2,4 % | −2,2 % |
| Autriche | 139 | −7,9 % | −5,1 % |
| Portugal (Madère) | 475 | −4,7 % | −3,9 % |
| Espagne | 4 828 | −1,1 % | −0,6 % |
| Grèce (Crète) | 255 | −3,6 % | +1,7 % (non significatif) |
| France | 24 874 | 0,0 % | −0,1 % |
| Suisse | 2 800 | +0,1 % | −1,0 % |

La France ne reçoit aucun nouveau réseau : le remplissage des jours manquants n'y change pas le score.

Plus nets par réseau de pluie : Vénétie −12 %, Autriche −8 %, Madère −7 %, Catalogne XEMA −3 %,
AEMET −1,3 %. Neutres : Ligurie, Lombardie, Piémont, Trentin, Sardaigne (historique arrêté fin 2023),
Slovénie, Crète. Débits : Piémont −1 % / −3 %, Guadalquivir et Hidrosur favorables sur très peu de
comptes rendus, Slovénie sans effet net, **Lombardie +5,3 % / +2,6 %** (surfaces du MNT non vérifiées).

**Gros débits** : au même nombre d'alertes (10 %), v14 repère 55,7 % des « gros et plus » contre 55,5 %
(J+1 : 53,7 / 53,3). La baisse du rappel du rapport à J+1 (0,628 → 0,604) vient du seuil choisi, pas
des probabilités.

**Choix pour le final** (`links-v14b.json`) : tous les réseaux de pluie ; débits du Piémont, du
Guadalquivir et d'Hidrosur ; sans la Lombardie (dégradation) ni la Slovénie (aucun gain prouvé, aucune
licence trouvée, trou 2025-2026). Autriche : aucune station de débit utilisable.

**Avant de pousser le modèle** : le serveur doit lire chaque réseau gardé, sinon ces canyons sont servis
sans une entrée apprise. Débits du Piémont : le temps réel ne donne que des hauteurs, à convertir par la
courbe de tarage (conversion non vérifiée en service, voir `extension-stations-2026-12-C.md`).

**Final entraîné** (`dataset-v14b`, `build/debit-model/final-v14`, chaîne `chain-final-v14.sh`), **non
exporté** : `modele_statistique/` reste en v13 tant que le serveur ne lit pas les nouveaux réseaux.
Avec les seuils qui seraient servis (hors-échantillon de `walkforward-v14`), gros débits repérés J0
66,3 → 68,6 %, J+1 64,5 → 66,8 % ; « très gros » sous-estimés 7,4 → 6,1 % ; précision des alertes
58,1 → 56,1 %, exactitude 76,1 → 75,4 %.

### Causes trouvées et test refait (`walkforward-v14c`, nuit du 07 au 08/12)

- **Liaisons à travers un lac** : la descente suit les lignes de rivière dessinées dans les lacs (val
  Bodengo relié à Olginate, à travers le lac de Côme). Accord du débit avec les comptes rendus : AUC
  0,87 sans lac, 0,72-0,75 avec. Plus de liaison avec 500 m de lac ou plus (`osm_waterways.Lakes`,
  `river_gauges.MAX_LAKE_KM`) : 58 liaisons v13 retirées (Hub'Eau 23, BAFU 18, SAIH 17), 1 déplacée.
- **Pluviomètres évincés** : les 8 plus proches étaient retenus même sans données à la date ; avant 2015,
  53 % des comptes rendus italiens et 55 % des espagnols en avaient perdu. Les canyons listent 32
  candidats et prennent les 8 plus proches qui mesurent (`meteofrance.MAX_CANDIDATES`).
- **Historiques arrêtés à 2015** (borne de la consigne de recherche) : AEMET depuis 2004, Vénétie et
  Slovénie depuis 2005, Lombardie depuis 2004 (jeu horaire `e7r2-7m84`), Tenerife depuis 2005, Val
  d'Aoste depuis 2004 (second envoi du formulaire, accord de l'utilisateur). Anciens dossiers gardés
  en `<dossier>-2015`. Deux pièges : le flux « 24 h » de la Vénétie ne listait que 31 stations à 23 h
  (une station retenue le reste désormais) ; ARSO a rendu 25 fichiers vides sans erreur (relancés,
  complétés par l'ancienne version).
- Piémont 2026 complété par formulaire (voir lot C).

| Groupe | J0 : v14 → v14c | J+1 : v14 → v14c |
|---|---|---|
| Tous | −0,42 → **−0,59 %** | −0,40 → **−0,56 %** |
| Italie | −2,4 → −3,3 % | −2,2 → −2,3 % |
| Espagne | −1,1 → −1,1 % | −0,6 → −1,3 % |
| Suisse | +0,1 → −0,6 % | −1,0 → −1,1 % |
| Trentin | −0,6 → −8,2 % | −3,7 → −9,0 % |
| Frioul | −3,3 → −8,6 % | −2,9 → −5,4 % |

(écarts à `walkforward-v13e`). Gros débits à 10 % d'alertes : inchangés (55,5 → 55,4 % ; J+1 53,3 → 53,4).

**Final** (`final-v14e`, décision de l'utilisateur du 08/12) : **tous les réseaux gardés**, y compris la
pluie de Sardaigne et les débits de Lombardie et de Slovénie : ces indicateurs servent partout ailleurs et
les groupes concernés (55, 47 et 149 comptes rendus) sont trop petits pour conclure le contraire
(`final-v14d`, sans eux, est abandonné). Réseaux = ceux de `walkforward-v14c`, dont viennent les seuils.

Seuil J+1 des « gros » plafonné à 0,29, valeur du v13 (`train.MAX_HORIZON_HIGH_THRESHOLD`) : l'optimiseur
le montait à 0,33 sur un coût presque plat (0,3769 à 0,3782), en repérant 61,1 % des gros débits au lieu
de 64,7 %.

Serveur : voir `extension-stations-2026-12-serveur.md`.

### Incidents

- 06/12 (après-midi) : deux autres redémarrages de session ; les calculs détachés ont survécu.
- 07/12 : PID d'un calcul détaché pris avec `pgrep -f chain-v13e.sh` juste après le lancement :
  c'était le shell de la commande elle-même. Relever le PID avec `ps -eo pid,etime,args` (le
  calcul a quelques secondes) avant d'attendre sur `kill -0`.
- 06/12 (soir) : `chain-v13d.sh` a attendu ~1 h 45 pour rien : une boucle d'attente
  `until ! pgrep -f "walkforward-v13c"` lancée dans un `bash -c` se trouvait elle-même (le motif
  est dans sa propre ligne de commande). Attendre un PID (`kill -0`) ou un fichier, pas un motif.
- 06/12 : la fin de la session précédente a tué le walk-forward v13a (au 3e pli) et le
  téléchargement du Piémont (102/287) : relancés détachés (`setsid nohup bash -c '…' &`), ce qu'il
  faut toujours faire pour les longs calculs.

## Reprendre le travail

1. Lire le tableau « Plan » ci-dessus et la dernière entrée du journal.
2. Données et scripts de test : `build/debit-model/` (non versionné) ; les scripts versionnés sont
   dans `scripts/debit_model/` (README : pipeline complet).
3. Règle machine : un seul entraînement à la fois (8 cœurs ; deux en parallèle rendent le réseau
   ~200× plus lent). Walk-forward ≈ 70 min.
