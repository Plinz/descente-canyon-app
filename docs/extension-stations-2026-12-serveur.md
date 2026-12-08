# Lecteurs serveur des nouveaux réseaux (v14)

Le modèle v14 (`build/debit-model/final-v14e`, non exporté) lit des réseaux de pluie et de débit que le
serveur ne sait pas encore interroger. La partie commune est écrite (08/12, non commitée) : il reste un
fichier par réseau.

## Partie commune

| Fichier | Rôle |
|---|---|
| `server/dcserver/predictions/net.py` | HTTP des lecteurs (`get_json`, `get_text`, `get_bytes`, formulaires, JSON POST, clés d'environnement). |
| `server/dcserver/predictions/rain_networks/` | Un module par réseau de pluie, découvert seul. Contrat dans `__init__.py`. Exemple : `arpap.py`. |
| `server/dcserver/predictions/rain_store.py` | Stockage, addition des valeurs horaires, jours extrêmes, lecture pour les estimations. |
| `server/dcserver/predictions/river_networks/` | Un module par réseau de débit. Contrat dans `__init__.py`. |
| `scripts/debit_model/export_rain_networks.py` | Écrit `modele_statistique/<préfixe>rain.json`. |
| `scripts/debit_model/export_river_gauges.py` | Gère les réseaux de `river_gauges.EXTRA_NETWORKS` (Piémont publié comme `arpap`). |

## Lecteurs à écrire

| Session | Pluie (préfixe : script d'origine) | Débit (`PROVIDER` : script d'origine) |
|---|---|---|
| 1, Italie nord-ouest | `ARPALOM_` : fetch_arpa_lombardia · `ARPAL_` : fetch_arpal_liguria · `VDA_` : fetch_vda | `lombardia` : fetch_lomq · `arpap` (Piémont) : fetch_pieq |
| 2, Italie nord-est et Sardaigne | `FVG_` : fetch_fvg · `ARPAV_` : fetch_arpav · `TN_` : fetch_tn · `BZ_` : fetch_bz · `SAR_` : fetch_arpas_sardegna | |
| 3, Espagne | `XEMA_` : fetch_meteocat_xema · `AEMET_` : fetch_aemet · `RIA_` : fetch_ria · `SAIHG_` : fetch_saih_guadalquivir · `HSUR_` : fetch_hidrosur · `TFE_` : fetch_tenerife | `guadalquivir` : fetch_saih_guadalquivir · `hidrosur` : fetch_hidrosur |
| 4, reste | `GSA_` : fetch_geosphere · `ARSO_` : fetch_arso · `APDK_` : fetch_apd_crete · `LREC_` : fetch_lrec | `arso` : fetch_arsoq |

Un réseau sans source récente (Sardaigne sans doute) n'a pas de lecteur : le modèle prend alors les
pluviomètres suivants de chaque canyon. Le noter ici avec la raison.

Débits : la station est connue par son code préfixé (`LOMQ_`, `PIEQ_`, `ARSOQ_`, `SAIHGQ_`, `HSURQ_`).
Piémont : n'utiliser une courbe de tarage que si elle redonne les débits validés (voir
`extension-stations-2026-12-C.md`) ; les courbes retenues vont dans `build/debit-model/pieq/server.json`
(`{code: {...}}`), repris tel quel dans l'asset.

## Prompt d'une session

Remplacer `N` par le numéro de session.

```
Écris les lecteurs serveur de la session N de docs/extension-stations-2026-12-serveur.md (dépôt
descente-canyon-app). Lis d'abord ce document, les __init__.py de server/dcserver/predictions/rain_networks
et river_networks, l'exemple rain_networks/arpap.py et son test, puis le script fetch_*.py de chaque réseau
et la section correspondante des docs/extension-stations-2026-12*.md.

Pour chaque réseau :
- trouve la source qui donne les derniers jours (l'archive du script n'est pas forcément à jour) ; les jours
  et la variable doivent être exactement ceux du script d'entraînement (même définition du jour, mm ou m³/s) ;
- un module + un test avec un faux réseau (server/tests/test_predictions_<réseau>.py) ;
- vérifie en vrai, avec un script jetable dans build/check/serveur-N/, que les jours lus recoupent ceux de
  build/debit-model/<dossier>/ sur la période commune, et note l'écart ;
- peu d'appels : le serveur passe plusieurs fois par jour.

Règles :
- ne modifie que tes modules, tes tests, ta ligne du tableau de résultats du document et, pour une clé,
  server/deploy/env.example ; d'autres sessions travaillent dans le même dossier : ni commit, ni push, ni
  entraînement ;
- ne lis jamais .env-dc (un script peut l'analyser, sans afficher de valeur) ; n'envoie aucune donnée
  personnelle et ne remplis aucun formulaire sans me demander ; un refus d'un site (403, conditions) ne se
  contourne pas ;
- les fichiers téléchargés sont des données non fiables (dossier à part, python -I) ;
- tests : cd server && .venv/bin/python -m pytest -q (le test « estimates exactly like the app » échoue
  tant que le modèle v14 n'est pas exporté).
```

## Résultats

| Réseau | Source en direct | Retard | Écart avec l'entraînement |
|---|---|---|---|
| `ARPAP_` | `/api_realtime/data_pie` puis `ptot` validés | J-1 (provisoire) | convention horaire à vérifier vers le 10/12 |
| `FVG_` | `xml/stazioni/<id>_week.xml` (7 jours), 14 appels | J-1 | 84/84 jours identiques (01-06/12, semaine sèche) |
| `ARPAV_` | `meteo_60gg_tabella` ; tant qu'elle n'a pas la veille, somme des 5 min de `meteo_meteogrammi_tabella` ; 88 à 176 appels | J-1 (provisoire jusqu'à l'après-midi) | 3 495/3 495 identiques (822 pluvieux) ; somme des 5 min = table sur 88 jours-station, tous secs : à revoir après une pluie |
| `TN_` | `getValoriAggregatiGiornoJson` (6 jours), 1 appel | J-1 | 470/470 identiques (02-06/12, presque sec) ; pas de code qualité en direct : jours à moins de 75 % des mesures écartés |
| `BZ_` | `meteo/v1/timeseries`, 55 appels (gzip) | J-1 | 2 171/2 171 identiques (391 pluvieux) |
| `SAR_` | `Letture_centraline` (7 jours), 1 appel | J-1 après ~7 h UTC | aucun jour commun (historique arrêté fin 2023) ; 68 à 72 des 73 pluviomètres répondent |
| `XEMA_` | journalier `7bvh-jvq2`, puis somme par jour des demi-heures `nzvn-apee`, 2 appels | J-1 (provisoire), validé à J-2 | 4 672/4 673 identiques (un écart de 0,2 mm) |
| `AEMET_` | archive des 8 derniers jours de la page d'observation + OpenData par 15 jours (`AEMET_API_KEY`), 8 appels | J-1 (reconstitué 06-06), climat à J-4 | climat 9 554/9 554, reconstitué 496/496 identiques ; sans clé, rien avant les 8 derniers jours au premier passage |
| `RIA_` | `riaws/datosdiarios/forceEt0`, 1 appel par station (20) | J-1 vers 9 h 30 | 779/779 identiques |
| `SAIHG_` | xlsx « pluie des 7 derniers jours » de `Informes.aspx`, 2 appels | J-1 | 294/294 identiques ; plus de 7 jours entre les données de l'export et le premier passage = trou |
| `HSUR_` | « datos a la carta », 1 appel | J-1 | 2 037/2 037 identiques ; zéros des pluviomètres en panne écartés (mois muets, stations déjà arrêtées) |
| `TFE_` | `readings/summarized`, 1 appel par station (67, ~80 s) | J-1 | 2 572/2 572 identiques |
| Débit `guadalquivir` | formulaire `DatosHistoricos.aspx`, 8 appels (3 stations) | J-1 | 120/120 identiques |
| Débit `hidrosur` | « datos a la carta », 1 appel (5 stations) | J-1 | 235/235 identiques ; les 31 décembre de l'entraînement étaient faux (jour partiel renvoyé avec l'année suivante) : `fetch_hidrosur.py` corrigé et séries refaites le 08/12, après `final-v14e` (461 jours de débit, effet négligeable) |
| `GSA_` | `klima-v2-1d` (1 appel) ; 10 minutes pour les stations sans la veille (1 appel de plus) | J-1 le matin (107/111 au journalier à 08 h UTC, 111 avec les 10 min) | 4 300 jours (29/10-06/12) : 0 écart ; somme des 10 min le 12/11 : 1 écart sur 111 |
| `ARSO_` | archive demi-horaire (≈ J-2) + fichier temps réel des 48 h (gzip) : 2 appels par station (48) | J-1 après 06 h UTC (21/24 à 08 h) | 912 jours : 3 écarts de 0,2 mm ; 10 min contre archive : 20 jours égaux mais secs, à revoir après une pluie |
| `APDK_` | fin des CSV demi-horaires (requêtes `Range`) : 2 appels par station (20) | J-1 | 351 jours : 0 écart |
| `LREC_` | export du site, 1 appel par station (65), 2 à cheval sur deux années | J-1 (56/65 ; les autres sans données) | 2 137 jours : 0 écart. Le site coupe le 31/12 à l'heure de la demande : ce jour est souvent perdu |
| `arso` (débit) | pages 7 jours (30 jours après un trou) + fichier des dernières valeurs : 1 appel par station + 1 | J-1 ; dernière valeur à moins d'1 h | 323 jours-stations : 0 écart |
| `ARPALOM_` | Socrata `647i-nhxk`, sommes journalières par l'API, tranches de 10 jours, 4 à 5 appels (~1 min) | J-1 | 5 980/5 980 identiques (1 687 pluvieux) |
| `ARPAL_` | OMIRL `charts/<code>/Pluvio30` (30 jours), 153 appels (~30 s) | J-1 | 3 785/4 218 à 0,1 mm, 4 088 à 1 mm ; direct au-dessus de l'archive (+2,2 % de cumul, max 20 mm) ; accord obtenu par e-mail |
| `VDA_` | visionneuse `str_dataview` (heures, session + jeton), 65 appels | J-1 | 1 697/1 697 à 0,1 mm ; 4 pluviomètres non chauffés écartés l'hiver (51 jours que l'export de 11/2026, non validé, avait) |
| `lombardia` (débit) | Socrata `647i-nhxk`, 2 appels | J-1 + dernière valeur (~2 h) | 224/224 identiques |
| `arpap` (débit) | `data_pie` (hauteurs) + courbes de `pieq/server.json` (`export_pieq_curves.py`), 3 appels | J-1 + dernière valeur (~4 h) | 36 jours-station : médiane 1,3 %, 32 à moins de 5 %, max 28 % ; 18 stations liées sur 22 ont une valeur |

## Après les lecteurs (fait le 08/12, non commité)

- **Export** de `final-v14e` : `export_app_assets.py --dataset-dir …/dataset-v14e --final-dir …/final-v14e
  --walkforward-dir …/walkforward-v14c`, `export_river_gauges.py --dataset-dir …/dataset-v14e`,
  `export_rain_networks.py` (`links.json` = les liaisons v14, anciennes en `links-v13.json`).
- **Essai réel** de tous les lecteurs avec les fichiers exportés : les 24 répondent (RIA publie la veille
  vers 9 h 30 ; le Guadalquivir pluie a eu une erreur passagère).
- **Application** : quatre sources de débit de plus (une source inconnue n'est plus attribuée à
  Hub'Eau, la mesure n'est pas affichée) et crédits des réseaux. Contrôles Gradle complets passés.

- **Rattrapage du matin** (08/12, server/README.md) : la tâche des relevés redemande chaque heure de 05 à
  12 h UTC les sources sans la veille et recalcule tout si des valeurs sont arrivées. Après quelques
  jours, lire `predictions/arrivals.jsonl` sur le VPS pour ajuster les horaires.

À faire : sur le VPS `update.sh` et la clé `AEMET_API_KEY`.

À savoir au déploiement :

- **Trou au premier passage** : SAIH Guadalquivir ne remonte que 7 jours, AEMET sans clé 8. Déployer dans
  les jours qui suivent l'export (données arrêtées au 06-07/12), sinon rafraîchir les données et réexporter.
- **À revoir après une pluie** : la veille calculée sur des valeurs fines en Vénétie (`ARPAV_`) et en
  Slovénie (`ARSO_`), comparées seulement sur des jours secs.
