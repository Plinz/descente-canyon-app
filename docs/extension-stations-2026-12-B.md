# Extension des pluviomètres, lot B : Sardaigne, Catalogne, Autriche, Slovénie (07/12/2026)

Récupération seule : aucun entraînement, rien de branché dans `meteoswiss.py`, `features.py`,
`build_dataset.py` ou le serveur. Plan d'ensemble : `docs/extension-stations-2026-12.md`.

## Résumé

Seuls les pluviomètres accessibles en temps réel sont gardés. Chiffres du 07/12/2026.

| Réseau | Script | Préfixe / dossier | Pluviomètres | Période | Jours-pluviomètre | Jour |
|---|---|---|---|---|---|---|
| Meteocat XEMA (Catalogne) | `fetch_meteocat_xema.py` | `XEMA_` / `xema` | 186 | 2005 → 05/12/2026 | 1,26 M | UTC (00-24) |
| GeoSphere (Autriche) | `fetch_geosphere.py` | `GSA_` / `gsa` | 265 | 2005 → 06/12/2026 | 1,94 M | 06-06 UTC |
| ARPAS (Sardaigne) | `fetch_arpas_sardegna.py` | `SAR_` / `sar` | 177 | fin 2016 → **31/12/2023** | 0,37 M | calendaire (00-24) |
| ARSO (Slovénie) | `fetch_arso.py` | `ARSO_` / `arso` | 96 | 2015 → 05/12/2026 | 0,39 M | 06-06 UTC |

Sorties dans `build/debit-model/<dossier>/` (`rain_sites.json` + `rain/<code>.json`), journaux
`build/debit-model/<dossier>-fetch.log`. Le jour 06-06 est daté du matin où il commence, comme
Météo-France et MeteoSwiss.

## Convention de date : corrélation avec les voisins

Méthode du lot 4 (3 voisins à 30 km au plus, depuis 2015). « Même jour » : le jour J des deux côtés.

| Réseau | Voisins (leur jour) | Paires | r veille | r même jour | r lendemain | Paires où le même jour est le meilleur |
|---|---|---|---|---|---|---|
| XEMA | SAIH Ebro (local) | 295 | 0,13 | **0,79** | 0,20 | 295 |
| XEMA | Météo-France (06-06) | 71 | 0,35 | **0,68** | 0,15 | 71 |
| GeoSphere | MeteoSwiss (06-06) | 42 | 0,23 | **0,85** | 0,22 | 42 |
| ARPAS | Météo-France, Corse (06-06) | 3 | 0,33 | **0,55** | 0,15 | 3 |
| ARPAS, 100 km au plus | Météo-France, Corse | 103 | 0,32 | **0,43** | 0,13 | 102 |
| ARSO | GeoSphere (06-06) | 65 | 0,18 | **0,84** | 0,24 | 65 |
| ARSO | OSMER Frioul (lot A) | 74 | 0,14 | **0,75** | 0,37 | 74 |

Rien à décaler.

## Meteocat XEMA

- Données ouvertes `analisi.transparenciacatalunya.cat` (Socrata, sans clé) : stations `yqwd-vj5e`,
  journalier `7bvh-jvq2` (depuis 1988, jusqu'à J-2), demi-horaire `nzvn-apee` (jusqu'à l'heure en
  cours, variable 35).
- Licence : « Llicència oberta d'ús d'informació - Catalunya » : citer la source (Generalitat de
  Catalunya, Servei Meteorològic de Catalunya), indiquer la date de dernière mise à jour, ne pas
  altérer le contenu.
- Gardées : les 186 stations « Operativa » présentes dans le demi-horaire des 3 derniers jours.
  Complétude médiane depuis 2015 : 99,9 %.
- Variable 1300 (jour UTC) : égale à la somme des demi-heures de 00:00 à 24:00 sur 8 stations-jours
  très pluvieux sur 8. La variable 1301 (08-08 UT, `--variable 1301`) suit un peu mieux
  Météo-France (0,74) et nettement moins bien le SAIH (0,63) : 1300 gardée.
- Pour le serveur : le journalier s'arrête à J-2, la veille se calcule avec `nzvn-apee`.

## GeoSphere Autriche

- API ouverte `dataset.api.hub.geosphere.at/v1`, 5 requêtes par seconde et 240 par heure.
  `klima-v2-1d` (`rr`, -1 = pas de pluie) et `klima-v2-10min` (mêmes numéros de station).
- Licence : CC BY 4.0 (vérifiée sur la fiche de `klima-v2-1d`).
- `rr` du jour J = 06:01 UTC J → 06:00 UTC J+1 : égal à la somme des 10 minutes sur 8 stations-jours
  sur 8.
- Gardées : stations en service avec une valeur journalière sur les 3 derniers jours et des 10
  minutes sur les 24 dernières heures. Beaucoup arrivent avec quelques heures de retard : avec une
  fenêtre de 3 h, la sélection changeait d'une heure à l'autre.
- Chaque station « combinée » est aussi publiée sous le numéro de l'appareil actuel (`group_id`),
  avec les mêmes valeurs : 183 doublons écartés, la série combinée (plus longue) est gardée.
- Complétude médiane depuis 2015 : 100 % (10e centile 99,1 %).
- Pour le serveur : le journalier de la veille est déjà là le matin pour la plupart des stations.

## ARPAS Sardaigne

- Couches ArcGIS publiques (`services6.arcgis.com/VdOe78ROZ6pyB2c8`) : une table par année
  (2016-2023, pluie `PCG`) et `Letture_centraline` (7 derniers jours, `pcg1`..`pcg7`, mise à jour
  chaque jour).
- Licence : l'historique est publié sur le portail « Rete meteo ARPAS » en CC BY 4.0. Le flux des
  7 jours n'affiche pas de licence, mais **ARPAS a autorisé son utilisation par e-mail** (réponse
  reçue par l'auteur de l'app, signalée le 07/12/2026) : l'app est gratuite et les données servent à
  la sécurité. Citer ARPAS dans les crédits. La couche des stations du tableau de bord porte
  « vietata la divulgazione senza preventiva autorizzazione » ; le script ne la lit pas, les
  positions viennent des tables annuelles.
- **Rien de publié pour 2024, 2025 et 2026.** Pour un test sur les comptes rendus depuis 2023, seule
  l'année 2023 est couverte. En service, le flux des 7 jours suffit.
- 177 pluviomètres du flux, tous avec un historique. 2016 est presque vide pour eux (216
  jours-pluviomètre ; 17 800 en 2017, puis 46 000 à 64 000 par an) : le réseau a été renouvelé, les
  anciens codes (125) ne sont pas dans le flux et ne sont pas raccordés.
- Complétude médiane sur la période de chaque série : 98,3 % (10e centile 91,1 %).
- Date : les voisins sont rares (la Corse seulement), mais le même jour est le meilleur chaque année
  de 2017 à 2023 (en 2019, de peu : 0,39 contre 0,37 pour la veille). Le flux temps réel, comparé
  les 1er et 2 décembre 2026 aux basculements horodatés de deux pluviomètres voisins du réseau
  régional (`sardegnacedoc.it`), compte en jour calendaire et pas en 06-06 ni 08-08. Cette
  comparaison ne départage pas jour local et jour UTC.
- Un jour réel au-dessus de 400 mm (446,4) : `meteoswiss.load_saih_series` coupe à
  `SAIH_MAX_DAY_MM = 400`, comme pour la Ligurie.

## ARSO Slovénie

- Archive `meteo.arso.gov.si/webmet/archive/` (demi-horaire des stations automatiques, une station
  et une année par requête, plus long échoue) et temps réel
  `.../observ/surface/text/sl/observationAms_si_latest.xml` (+ `recent/`, 48 h).
- Licence : réutilisation libre avec mention de la source. La page « Re-use Conditions » demande
  « Slovene Public Information », EARS - meteo.si ; la page « About » (vue par une recherche
  seulement) demande « Source: ARSO ».
- Gardées : les 96 stations automatiques de l'archive présentes dans le fichier temps réel avec une
  valeur de pluie (rapprochement par position). Les pluviomètres manuels n'ont pas de temps réel.
- Les horodatages de l'archive sont la fin de la demi-heure en CET (UTC+1 toute l'année). Le jour
  calculé (07:00 → 07:00 CET) est égal au « cumul de 24 h à 7 h » publié par ARSO (daté du matin de
  fin) sur 572 jours pluvieux sur 572 (5 stations, 2025). Un jour demande 44 demi-heures sur 48.
- 94 séries commencent en 2015 ou 2016. Aucune station-année sous 400 mm.

## Pour brancher (non fait)

- Préfixes `XEMA_`, `GSA_`, `SAR_`, `ARSO_` dans `meteoswiss.EXTRA_RAIN`,
  `features.AUTOMATIC_RAIN_PREFIXES` et `EXTRA_RAIN_COUNTRY` (`pays` du catalogue : Espagne,
  Autriche, Italie, Slovénie).
- La Catalogne a aussi des pluviomètres SAIH et Météo-France voisins : lire son groupe à part dans
  le test.
- Lecteurs serveur seulement pour les réseaux gardés après le walk-forward.
