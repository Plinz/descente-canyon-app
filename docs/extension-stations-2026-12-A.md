# Lot A : pluie d'Italie nord-est et Alpes (07/12/2026)

Récupération seule : aucun entraînement, rien de branché. Sorties dans `build/debit-model/<dossier>/`
(`rain_sites.json` + `rain/<code>.json`), logs `build/debit-model/<dossier>-fetch.log`. Scripts de
contrôle (non versionnés) dans `build/debit-model/rain-a/` (`stats.py`, `corr.py`, `fvg_hours.py`,
`bz_dst.py`).

| Région | Script / préfixe | Pluviomètres | Période | Licence |
|---|---|---|---|---|
| Frioul-Vénétie julienne | `fetch_fvg.py` / `FVG_` | 37 | 2005 → 06/12/2026 | CC BY-SA 3.0 IT |
| Vénétie | `fetch_arpav.py` / `ARPAV_` | 187 | 2010 → 06/12/2026 | CC BY 3.0 |
| Trentin | `fetch_tn.py` / `TN_` | 107 | 2005 → 06/12/2026 | CC BY 4.0 |
| Haut-Adige | `fetch_bz.py` / `BZ_` | 61 | 31/07/2014 → 06/12/2026 | CC0 |
| Val d'Aoste | `fetch_vda.py` / `VDA_` | 64 | 2015 → 06/12/2026 | CC BY 4.0 |

Seuls les pluviomètres du flux temps réel sont gardés.

## Sources

- **Frioul** : archive `meteo.fvg.it` (tableaux journaliers par station et année, jusqu'à la veille),
  temps réel `dev.meteo.fvg.it/xml/stazioni/<id>_week.xml` (7 jours). Conditions : citer « ARPA FVG -
  OSMER e GRN », même licence à la redistribution, **pas de republication des données temps réel avant
  24 h**. L'archive exige les cookies de session et de bandeau ; sa case « j'accepte » renvoie à ces
  conditions. Le flux temps réel a bien plus de stations sans historique ici (136 le 07/12, dont 51 sur la liste de la protection civile) : demande n° 5 de `demandes-donnees-2026-12.md` (la banque publique de la Région s'arrête en 2012).
  Muggia Pluvio et Pontebba ne sont pas raccordés.
  **Accord d'ARPA FVG obtenu par e-mail par l'utilisateur** (indiqué le 07/12) ; son usage : les
  données de moins de 24 h ne sont pas republiées, elles servent au calcul et sont affichées pour la
  sécurité avec la mention de la source.
- **Vénétie** : `api.arpa.veneto.it/REST/v1/` (`meteo_storici*` validé, arrêté au 31/10/2026 ;
  `meteo_60gg*` jusqu'à la veille ; `meteo_ultime24ore`).
- **Trentin** : `storico.meteotrentino.it` (Hydstra, un zip CSV par station) et
  `dati.meteotrentino.it/service.asmx` (`getValoriAggregatiGiornoJson`, 6 jours). Qualités gardées :
  1 et 145 ; écartées : 90, 140, 151, 255.
- **Haut-Adige** : `geoservices.buergernetz.bz.it/services/meteo/v1/` (nouvelle adresse), mesures à
  5 ou 10 min, journée gardée à 90 % de présence. L'heure répétée d'octobre compte deux fois (les
  15 dimanches concernés ont été relus : 52 jours-station remontés, surtout le 28/10/2018).
- **Val d'Aoste** : historique par le formulaire `str_dataview_download` (pas journalier,
  « Precipitazione ufficiale », 50 stations par demande), rempli le 07/12 à la demande de
  l'utilisateur ; les deux zips sont dans `build/debit-model/vda/export/`. Temps réel : visionneuse
  `presidi2.regione.vda.it/str_dataview` (30 jours). Dans l'export, un jour reste vide s'il est
  mesuré à moins de 90 %, de même que l'hiver des pluviomètres non chauffés (4 des 64 ont moins de
  la moitié de janvier-février 2021-2025) ; la visionneuse affiche quand même un total, **à ne pas
  prendre tel quel côté serveur en hiver**. Année en cours non ou partiellement validée.

## Complétude

| Réseau | Jours | Complétude médiane depuis 2015 (10e centile) | Total 2025 médian |
|---|---|---|---|
| Frioul | 257 823 | 99,8 % (98,4 %) | 1 576 mm |
| Vénétie | 1 063 997 | 99,8 % (99,6 %) | 1 248 mm |
| Trentin | 651 226 | 99,2 % (89,7 %) | 1 223 mm |
| Haut-Adige | 237 737 | 99,7 % (99,4 %) | 907 mm |
| Val d'Aoste | 256 574 | 97,7 % (90,9 %) | 836 mm |

Début au plus tard le 01/01/2015 : Frioul 32/37, Vénétie 165/187, Trentin 101/107, Haut-Adige 45/61,
Val d'Aoste 46/64. Quelques jours
dépassent 400 mm (Frioul 2, Vénétie 1) : `load_saih_series` les coupe (`SAIH_MAX_DAY_MM`).

## Convention de date

| Réseau | Jour | Preuve |
|---|---|---|
| Frioul | UTC 00-24 | somme des heures UTC 01..24 = valeur journalière, 24 jours pluvieux sur 24 |
| Vénétie | heure solaire (UTC+1) | commentaire du code de la page ARPAV (« toutes les dates sont en solaire ») ; limite du jour non recalculée |
| Trentin | heure solaire, minuit à minuit ; la ligne horodatée J+1 00:00 est le jour J | note d'extraction du portail ; pas de trou au passage à l'heure d'été |
| Haut-Adige | jour local (CET/CEST) | horodatages de l'API |
| Val d'Aoste | UTC 00-24 | valeur journalière = somme des heures GMT de la même date (3 stations) ; export = visionneuse sur 1 817 jours-station (écart ≤ 0,1 mm) |

Corrélation avec les 3 voisins à ≤ 30 km (méthode du lot 4) : le même jour gagne, rien à décaler.

| Réseau vs voisins | Paires | r veille | r même jour | r lendemain |
|---|---|---|---|---|
| Trentin vs ARPA Lombardia | 105 | 0,20 | **0,82** | 0,21 |
| Vénétie vs Trentin | 194 | 0,23 | **0,84** | 0,24 |
| Vénétie vs Frioul | 77 | 0,23 | **0,82** | 0,21 |
| Frioul vs Vénétie | 41 | 0,18 | **0,83** | 0,21 |
| Haut-Adige vs Trentin | 91 | 0,25 | **0,81** | 0,22 |
| Haut-Adige vs ARPA Lombardia | 22 | 0,24 | **0,76** | 0,20 |
| Haut-Adige vs MeteoSwiss (06-06) | 20 | 0,41 | **0,72** | 0,12 |
| Val d'Aoste vs ARPA Piemonte | 130 | 0,31 | **0,78** | 0,27 |
| Val d'Aoste vs MeteoSwiss (06-06) | 112 | 0,29 | **0,64** | 0,14 |

Temps réel contre archive sur les jours communs : Vénétie 767/767 identiques ; Trentin 629/629 à
0,2 mm près ; Frioul 252/252 (semaine sèche).

## Pluies de plus de 400 mm (07/12)

`load_saih_series` retire tout jour au-dessus de 400 mm. Sur les 19 réseaux : 28 de ces jours sont
réels (Ligurie 18, Piémont 6, Frioul 2, Vénétie 1, Sardaigne 1), un pluviomètre du même réseau à
moins de 30 km ayant mesuré au moins 257 mm ; les 616 autres sont des pannes (615 au SAIH Èbre,
jusqu'à 4 288 mm, 1 en Crète), voisins à 89 mm au plus. Règle proposée : garder un jour au-dessus de
400 mm si un voisin a au moins 200 mm, plafond 1 000 mm. Essayée sur une copie du chargeur : les 28
jours reviennent, rien d'autre ne change.

Reprise le 07/12 par une autre session dans `meteoswiss.py` et au serveur
(`predictions/rain_limits.py`), avec une variante : les 5 plus proches voisins, à un jour près. Les
chiffres ci-dessus sont ceux de la règle à 30 km le même jour. Le jour crétois écarté (435,6 mm,
trois voisins à 89 mm au plus) est le moins sûr : un orage très local reste possible.
