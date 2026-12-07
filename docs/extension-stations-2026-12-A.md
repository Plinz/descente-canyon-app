# Lot A : pluie d'Italie nord-est et Alpes (07/12/2026)

Récupération seule : aucun entraînement, rien de branché. Sorties dans `build/debit-model/<dossier>/`
(`rain_sites.json` + `rain/<code>.json`), logs `build/debit-model/<dossier>-fetch.log`. Scripts de
contrôle (non versionnés) dans `build/debit-model/rain-a/` (`stats.py`, `corr.py`, `fvg_hours.py`).

| Région | Script / préfixe | Pluviomètres | Période | Licence |
|---|---|---|---|---|
| Frioul-Vénétie julienne | `fetch_fvg.py` / `FVG_` | 37 | 2005 → 06/12/2026 | CC BY-SA 3.0 IT |
| Vénétie | `fetch_arpav.py` / `ARPAV_` | 187 | 2010 → 06/12/2026 | CC BY 3.0 |
| Trentin | `fetch_tn.py` / `TN_` | 107 | 2005 → 06/12/2026 | CC BY 4.0 |
| Haut-Adige | `fetch_bz.py` / `BZ_` | 61 (téléchargement à finir) | 2012 → 06/12/2026 | CC0 |
| Val d'Aoste | `fetch_vda.py` / `VDA_` | 64 | **30 jours seulement** | CC BY 4.0 |

Seuls les pluviomètres du flux temps réel sont gardés.

## Sources

- **Frioul** : archive `meteo.fvg.it` (tableaux journaliers par station et année, jusqu'à la veille),
  temps réel `dev.meteo.fvg.it/xml/stazioni/<id>_week.xml` (7 jours). Conditions : citer « ARPA FVG -
  OSMER e GRN », même licence à la redistribution, **pas de republication des données temps réel avant
  24 h**. L'archive exige les cookies de session et de bandeau ; sa case « j'accepte » renvoie à ces
  conditions. Le flux temps réel a bien plus de stations (protection civile) sans historique ici.
  Muggia Pluvio et Pontebba ne sont pas raccordés.
- **Vénétie** : `api.arpa.veneto.it/REST/v1/` (`meteo_storici*` validé, arrêté au 31/10/2026 ;
  `meteo_60gg*` jusqu'à la veille ; `meteo_ultime24ore`).
- **Trentin** : `storico.meteotrentino.it` (Hydstra, un zip CSV par station) et
  `dati.meteotrentino.it/service.asmx` (`getValoriAggregatiGiornoJson`, 6 jours). Qualités gardées :
  1 et 145 ; écartées : 90, 140, 151, 255.
- **Haut-Adige** : `geoservices.buergernetz.bz.it/services/meteo/v1/` (nouvelle adresse), mesures à
  5 ou 10 min, journée gardée à 90 % de présence.
- **Val d'Aoste** : visionneuse `presidi2.regione.vda.it/str_dataview` (30 jours, ce que la page
  propose). L'historique passe par le formulaire `str_dataview_download` (nom, e-mail, profession,
  motif, acceptation licence et confidentialité) : **non rempli**, à faire par l'utilisateur.

## Complétude

| Réseau | Jours | Complétude médiane depuis 2015 (10e centile) | Total 2025 médian |
|---|---|---|---|
| Frioul | 257 823 | 99,8 % (98,4 %) | 1 576 mm |
| Vénétie | 1 063 997 | 99,8 % (99,6 %) | 1 248 mm |
| Trentin | 651 226 | 99,2 % (89,7 %) | 1 223 mm |

Début au plus tard le 01/01/2015 : Frioul 32/37, Vénétie 165/187, Trentin 101/107. Quelques jours
dépassent 400 mm (Frioul 2, Vénétie 1) : `load_saih_series` les coupe (`SAIH_MAX_DAY_MM`).

## Convention de date

| Réseau | Jour | Preuve |
|---|---|---|
| Frioul | UTC 00-24 | somme des heures UTC 01..24 = valeur journalière, 24 jours pluvieux sur 24 |
| Vénétie | heure solaire (UTC+1) | commentaire du code de la page ARPAV (« toutes les dates sont en solaire ») ; limite du jour non recalculée |
| Trentin | heure solaire, minuit à minuit ; la ligne horodatée J+1 00:00 est le jour J | note d'extraction du portail ; pas de trou au passage à l'heure d'été |
| Haut-Adige | jour local (CET/CEST) | horodatages de l'API |
| Val d'Aoste | UTC 00-24 | valeur journalière = somme des heures GMT de la même date (3 stations) |

Corrélation avec les 3 voisins à ≤ 30 km (méthode du lot 4) : le même jour gagne, rien à décaler.

| Réseau vs voisins | Paires | r veille | r même jour | r lendemain |
|---|---|---|---|---|
| Trentin vs ARPA Lombardia | 105 | 0,20 | **0,82** | 0,21 |
| Vénétie vs Trentin | 194 | 0,23 | **0,84** | 0,24 |
| Vénétie vs Frioul | 77 | 0,23 | **0,82** | 0,21 |
| Frioul vs Vénétie | 41 | 0,18 | **0,83** | 0,21 |
| Val d'Aoste vs ARPA Piemonte (30 jours) | 128 | −0,09 | **0,83** | 0,00 |

Temps réel contre archive sur les jours communs : Vénétie 767/767 identiques ; Trentin 629/629 à
0,2 mm près ; Frioul 252/252 (semaine sèche).

## Reste à faire

1. Haut-Adige : attendre la fin du téléchargement (`done` dans `bz-fetch.log`, `rain_sites.json`
   écrit à la fin). Les fichiers de ce passage ont été lus avant la correction de l'heure répétée
   d'octobre : un jour par an peut être sous-estimé. Supprimer `bz/rain/` et relancer (≈ 1 h 30),
   ou relire ces seuls jours.
2. Haut-Adige : corrélation (`corr.py bz tn,arpalom`) et complétude (`stats.py bz`), pas faites.
3. Val d'Aoste : obtenir l'export historique, puis écrire sa lecture ; d'ici là le réseau est
   inutilisable (moins de 365 jours).
