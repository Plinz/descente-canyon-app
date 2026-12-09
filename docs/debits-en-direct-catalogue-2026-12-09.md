# Débits en direct pour tout le catalogue — recherche du 8–9 décembre 2026

Question : 2 218 canyons sur 4 127 n'ont aucun débit de rivière mesuré dans l'appli (fichier d'estimations publié le
9/12 à 07:35 UTC). Où trouver des mesures en direct pour les couvrir ?

Méthode : quatre recherches parallèles (Italie ; péninsule ibérique et îles ; Alpes, Allemagne et France hors Hub'Eau ;
reste du monde). Chaque source a été appelée pour de vrai le 8/12 en soirée ; une source non appelée est notée « non vérifiée ».
Aucun compte, aucune clé, aucun formulaire, aucun CAPTCHA n'a été utilisé, rien n'a été modifié dans le dépôt de l'appli.
J'ai recoupé moi-même : Hub'Eau Antilles, la page HND Bavière, l'API Protection civile Frioul, la liste de débits ARPAV et la
position de la jauge de Vaud. Les licences lues dans des résumés de recherche (et non sur la page elle-même) sont signalées.

Les listes de stations (JSON, WGS84) sont dans `build/live-sources-2026-12/` du dépôt principal (non versionné).

## 1. L'état des lieux (fichier publié, 9/12)

| | canyons | sorties depuis 2023 |
|---|---|---|
| catalogue | 4 127 | 36 265 |
| débit en direct | 1 865 | |
| débit d'hier seulement | 44 | |
| **aucun débit** | **2 218** | **5 664 (16 %)** |

Dont 280 sans coordonnées (aucune source ne peut les aider). Sans débit par pays (canyons / sorties) : France 773 / 2 650,
Italie 370 / 1 047, Espagne 318 / 682, Portugal 147 / 475, Grèce 115 / 255, Suisse 109 / 329, Autriche 74 / 69, Allemagne 53 / 11.

## 2. Résultat principal : le plus gros gain n'est pas une nouvelle source

Comptage en cascade (chaque canyon compté une fois, distance à vol d'oiseau, **borne haute** : le lien « même rivière » n'est pas
vérifié). Seuil 10 km pour les nouvelles sources.

| étape | canyons gagnés | sorties |
|---|---|---|
| A. Antilles : stations Hub'Eau déjà lisibles | 23 | 39 |
| **B. Jauges déjà lues par l'appli : au moins 3 à moins de 30 km** | **1 011** | **3 109** |
| B2. 1 ou 2 jauges déjà lues à moins de 15 km | 48 | 513 (dont Versoud 365) |
| C. Nouveau débit, licence ouverte | 73 | 172 |
| D. Nouveau débit, conditions à confirmer | 23 | 23 |
| E. Niveau d'eau seul, licence ouverte (Italie) | 101 | 301 |
| F. Niveau seul, conditions inconnues | 11 | 8 |
| G. Accord à obtenir (Grèce HCMR) | 28 | 98 |
| **reste sans rien** | **620** | **1 401** |

À 20 km au lieu de 10 : C 114, D 39, E 144, F 22, G 65 ; il reste 472 canyons / 1 129 sorties (Portugal 128, Espagne 106,
Grèce 41, France 31, Italie 30, Dominique 24, Nouvelle-Zélande 24, Jordanie 20).

### Pourquoi B est crédible

Test sur les canyons à au moins 30 sorties (médiane de la concordance « même mois » entre le débit relatif de la jauge et le
niveau rapporté, part des canyons ≥ 0,70) :

| choix de jauge | canyons | médiane | ≥ 0,70 | < 0,60 |
|---|---|---|---|---|
| jauge déjà affichée : sur le cours d'eau (aval) | 434 | 0,79 | 78 % | 8 % |
| géographie seule : la plus proche à 30 km | 820 | 0,77 | 67 % | 16 % |
| géographie seule : médiane des 3 plus proches, 30 km | 863 | 0,77 | 70 % | 12 % |
| géographie seule : médiane des 5 plus proches, 50 km | 869 | 0,78 | 73 % | 10 % |
| témoin : une jauge à 100–200 km | 766 | 0,62 | 28 % | 44 % |

(Les voisines déjà affichées, 0,85, sont triées sur ces mêmes sorties : comparaison non pertinente.) La qualité baisse avec la
distance (0–5 km : 0,80 ; 20–30 km : 0,73) et selon le pays (Italie 0,69 avec une seule jauge, 0,77 avec la médiane de 5).
Limite : ce serait une « tendance des rivières voisines » (plus haut / plus bas que d'habitude), pas un débit en m³/s du canyon.
C'est un choix d'affichage à décider, pas un correctif technique.

## 3. Sources nouvelles utilisables

Toutes sans authentification. « Q » = débit, « H » = niveau. Gain = canyons sans débit à moins de 10 km / sorties
(hors ceux déjà atteints par A et B).

| source | stations en direct | gain | licence | fragilité |
|---|---|---|---|---|
| **ARPAV Vénétie** (même API que le lecteur de pluie) | 38 Q, 111 H | 18 / 67 | CC BY 4.0 | faible, API REST |
| **Protection civile Frioul-Vénétie Julienne** | 15 Q, 129 H | 9 / 62 | CC BY 4.0 (citer la source) | faible, API Swagger documentée |
| **HND Bavière** | 520 Q | 26 / 12 | CC BY 4.0 (LfU) | moyenne : page HTML unique, pas d'API |
| **CH Cantábrico** (Asturies, Cantabrie) | 110 Q, 136 H | 12 / 28 | réutilisation libre, citer | moyenne : AJAX non documenté |
| SIR Toscane | 84 Q, 187 H | 8 / 20 | CC BY-SA 4.0 | forte : JS volontairement obscurci |
| CH Miño-Sil | 50 Q | 3 / 6 | SAIH réutilisable | scraping HTML, cookies |
| Vorarlberg, Carinthie, Salzbourg, Haute-Autriche | 45 + 74 + 25 + 4 Q | quasi nul (peu de lacunes) | CC BY (sauf Salzbourg : non trouvée) | moyenne |
| Tessin (OASI) | 23 Q | peu | gratuit, citer | CSV documenté |
| BoM Australie (KiWIS) | 46 Q | 2 / 1 | CC BY (lu via recherche) | faible, API documentée ; retard ~1 jour |
| Environment Canterbury (NZ) | 147 Q | 6 / 0 | CC BY 4.0 | faible |

Conditions à confirmer (D) : Vaud (24 Q ; la jauge Eau-Froide à Roche est à 1,7 km du canyon Eau Froide, **72 sorties**, le plus
gros gain unitaire ; licence non trouvée), Saint-Gall (37 Q, usage privé possible : demander), Berne (30 Q, fichier servi tronqué),
Soleure (21 Q), Bade-Wurtemberg (255 Q, accord LUBW requis, 3 canyons), Duero/SIRCA (183 Q, quasi sans canyon, consentement écrit
exigé), conseils NZ Hilltop (Horizons et Hawke's Bay en l/s), DGA Chili (18 Q, scraping), Croatie (42 Q, 1 canyon).

Niveau seul (E/F) : **MeteoHub / Agenzia ItaliaMeteo** (906 stations H, CC BY 4.0 par réseau ; ~10 jours d'historique anonyme,
pas de débit, zéro local variable, pas de code de station) = 69 canyons / 137 à 20 km à lui seul ; Val d'Aoste (23 H, PDF
horaires) = 11 canyons / 16 sorties ; Tyrol (89 H, `OGD_W.csv`, CC BY 4.0) ; Haute-Autriche (175 H) ; Ligurie OMIRL
(60 H, seulement 7 hors MeteoHub) ; InfoÁgua Portugal (43 H, 2 jours d'historique, 13 canyons à 20 km) ; Népal BIPAD (163 H).
Afficher un niveau demande un changement d'appli et d'accumuler un historique côté serveur.

## 4. À faire par toi (accord, compte ou courriel)

| qui | pourquoi | contact |
|---|---|---|
| HCMR Grèce (91 stations H) | **28 canyons / 98 sorties** à 10 km (Samothrace, Sperchios, Voïdomatis, Crète) ; CC BY-NC, bots interdits, exports limités à 5/jour | elias@hcmr.gr |
| RiscBal / UIB (Baléares, 55 stations H, 10 min) | 16 canyons de Majorque / 99 sorties à moins de 5 km ; API répond 401 | riscbal@uib.cat |
| Vaud (DGE) | licence de la jauge Eau-Froide | via vhv.ch |
| Saint-Gall | autorisation | hydrometrie.awe@sg.ch |
| Tyrol | demander les débits (seuls les niveaux sont ouverts) | hydrographie@tirol.gv.at |
| Soleure / Bade-Wurtemberg | conditions / accord | afu@bd.so.ch, hvz@lubw.bwl.de |
| Toscane | flux propre avant scraping | servizio.idrologico@regione.toscana.it |
| Val d'Aoste | étendre le lecteur de pluie (viewer avec jeton CSRF) ou courriel | u-idrografico@regione.vda.it |
| Trentin, Abruzzes | pas de flux public trouvé | uff.dighe@provincia.tn.it, centro.funzionale@regione.abruzzo.it |
| MeteoGalicia, Euskalmet | clé gratuite (non vérifiées, ~5 canyons) | administracion-web.meteogalicia@xunta.gal ; opendata.euskadi.eus |
| SAIH Júcar | ~40 canyons sans débit mais 14 sorties ; renvoie « Request Rejected » | contacto@chj.es |
| Açores | 75 canyons, REDEHIDRO en 403 | info.dra@azores.gov.pt |
| Bulgarie, Croatie, Népal, Chili, Dominique | conditions de réutilisation | meteo.bg, voda@voda.hr, dg@dhm.gov.np, DGA, weather.gov.dm |

## 5. Impasses

- **GloFAS / EFAS (modélisé, pas mesuré)** : GloFAS via Open-Meteo, grille 5 km. Contre Hub'Eau sur 14 bassins de 5–50 km² : 4 à
  moins d'un facteur 2, erreur médiane ×4, pire cas ×4 000 ; contre 41 jauges Chili/Australie/NZ : 3 dans un facteur 2. À ne jamais
  montrer en m³/s ; au mieux une « tendance régionale » étiquetée. EFAS : temps réel réservé aux partenaires.
- France hors Hub'Eau : aucune jauge ouverte supplémentaire (EDF : données annuelles ; SMIAGE Maralpin : connexion + reCAPTCHA,
  robots interdit). Corse et Pyrénées : seulement des recherches génériques.
- Trentin : floods.it s'arrête au 11/01/2024. Abruzzes : rien. HIS-Central ISPRA : demande un enregistrement (non fait).
- Tage, Ségura (connexion), SNIRH Portugal (403), WMS national MITECO (erreur), Canaries (rien d'ouvert), Madère (pas de niveau
  de rivière publié), Açores (403), Valais/Obwald/Nidwald/Uri/Glaris/Schwytz (aucun flux lisible), Grisons (secret client dans la
  page : non utilisé), Fribourg (ouvre une session invité automatique : aucune donnée appelée), Bulgarie (usage personnel),
  Monténégro, Macédoine du Nord, Turquie, Maroc, Oman, Jordanie, Cap-Vert, Maurice, Dominique, Bolivie : rien d'exploitable.
- Madagascar, Venezuela, Chine : canyons sans position. Djibouti : non cherché.

## 6. Trouvailles dans les sources déjà lues

- **Antilles** : Hub'Eau a 60 stations en service en Martinique (35 avec un débit depuis le 7/12) et 19 en Guadeloupe (13), et le
  fichier `river_gauges.json` n'en lie aucune. 23 canyons concernés (11 Martinique + 12 Guadeloupe ; 35 des 46 canyons martiniquais
  n'ont pas de coordonnées). Aucun nouveau lecteur : probablement le seul fichier de liaisons à régénérer. Cause non étudiée.
- **SAIH Ebro** : A051 (Cinca à Escalona, aval du Yaga, ~65 sorties Trasito + Gallisué) et A250 (Gállego à Búbal) sont dans les
  liaisons candidates mais absents de l'affichage (règles de validation ou régulation, à examiner). A401, A402, A403 (Valira,
  Andorre) ne sont pas liées (6 canyons, 8 sorties). Valeurs en direct non vérifiées (clé serveur).
- **Lombardie / Piémont** : l'appli ne lit que le débit ; 104 niveaux en direct (Lombardie) et 107 (Piémont) existent via MeteoHub.

## 7. Plan proposé (par rapport gain / effort)

1. Décider si l'appli affiche une « tendance des rivières voisines » pour les ~1 000 canyons du cas B (gain 3 109 sorties,
   aucune nouvelle source). Le test ci-dessus la place presque au niveau des jauges du propre cours d'eau.
2. Antilles : régénérer les liaisons (23 canyons).
3. ARPAV et Frioul : deux lecteurs `river_networks` à licence CC BY et API documentée (27 canyons / 129 sorties à 10 km), puis HND
   Bavière (26 canyons) et Cantábrico (12).
4. Envoyer les courriels HCMR et RiscBal (gros gains, à toi).
5. Niveaux d'eau (MeteoHub) : seulement si tu acceptes un affichage de niveau ; accumuler l'historique côté serveur d'abord.

Un nouveau réseau = un module serveur + un fournisseur dans `RiverGaugeSource` de l'appli : toute nouvelle source exige une
version de l'appli. Rien de tout cela n'est fait ni poussé sur main.

## 8. Mise en œuvre (9 décembre, décisions de l'utilisateur : B et Antilles)

- **B, « tendance des rivières voisines »** : `display_gauges.regional`. Pour un canyon qui a moins de 15 comptes rendus
  (donc dont aucune voisine ne peut être jugée) et aucune jauge sur son cours d'eau : les 3 jauges non régulées les plus
  proches à moins de 30 km, à condition d'en avoir une à moins de 15 km ou trois à moins de 30 km. L'appli les affiche déjà
  comme « Rivière voisine mesurée, à X km : pas la rivière du canyon. Elle donne seulement une tendance » avec le verdict « plutôt
  haut/bas pour cette rivière » : aucun changement d'appli, le fichier `river_gauges.json` suffit (lu par le serveur à chaque
  passage après `git pull`). Un canyon à 15 comptes rendus ou plus dont aucune voisine ne concorde n'en reçoit pas (les sorties
  contredisent les jauges proches).
- **Antilles** : cause = Hub'Eau 971/972 exclus du lieur (`OVERSEAS_REGIONS`) et pas de réseau OSM pour ces îles. Ajout d'un
  réseau Antilles (extraits Geofabrik Guadeloupe et Martinique, `antilles-waterways.gpkg` et `antilles-water.gpkg` selon la recette de
  `osm_waterways.py`), comme La Réunion. Résultat : 5 canyons sur leur cours d'eau, 10 canyons antillais en tout avec une jauge.
  Le chiffre de 23 canyons du §2 était une borne à vol d'oiseau ; il reste limité par les coordonnées (35 des 46 canyons de la
  Martinique n'en ont pas) et par les jauges avec plus d'un an d'historique (39 sur 46).
- **Effet sur le fichier** : +755 canyons affichés (750 en tendance voisine, 5 sur leur cours d'eau : France 433, Italie 90, Suisse
  81, Espagne 69, Autriche 50, Allemagne 26, Andorre 4), +102 stations, 4,46 → 5,07 Mo. Rien d'existant n'est modifié (0 entrée
  changée, 0 retirée). 311 tests serveur passent. L'estimation de 1 059 canyons du §2 est une borne haute : la règle ne
  s'applique qu'aux canyons de moins de 15 comptes rendus, et il faut des jauges avec plus d'un an d'historique.
