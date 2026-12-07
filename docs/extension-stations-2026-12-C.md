# Passe complète, lot C : débits de Lombardie, Piémont, Autriche et Slovénie (07/12/2026)

Récupération seule : aucun entraînement, rien de branché dans `link_river_gauges.py`,
`build_dataset.py` ou le serveur. Suivi général : `extension-stations-2026-12.md`.

## Résultat

Sorties au format de `fetch_bafu.py` / `fetch_aca.py` : `build/debit-model/<dossier>/sites.json`
(code, position, label, river, areaKm2) et `series/<code>.json` (code_site, dates, q en l/s),
débits journaliers depuis 2000.

| Dossier | Source | Stations | Série commencée au plus tard en 2010 | Jours (médiane) | Surfaces : officielles / MNT / aucune |
|---|---|---|---|---|---|
| `lomq` | ARPA Lombardia | 35 | 16 | 5 286 | 0 / 34 / 1 |
| `pieq` | ARPA Piemonte | 135 | 125 | 7 076 | 133 / 2 / 0 |
| `ehyd` | eHYD (Autriche) | 624 | 604 | 8 766 | 612 / 2 / 10 |
| `arsoq` | ARSO (Slovénie) | 183 | 140 | 8 698 | 122 / 43 / 18 |

Les stations qui commencent après 2010 n'ont pas d'historique plus ancien à la source (19 des 35
capteurs lombards, par exemple).

## Historique et temps réel : il y a des trous

| Source | Historique validé jusqu'au | Temps réel | Trou à ce jour |
|---|---|---|---|
| Lombardie | 31/12/2025 | quelques heures de retard ; conservé depuis le 08/05/2026 | comblé le 07/12 par le formulaire (32 stations ; voir plus bas) |
| Piémont | 31/12/2025 | **3 jours glissants, hauteurs d'eau seulement** | 01/01 au 03/12/2026, comblé par le formulaire pour les stations utilisées (28 avec au moins 200 jours) |
| Autriche | 31/12/2023 | valeur courante seulement (249 des 624 stations) | depuis le 01/01/2024 |
| Slovénie | 31/12/2024 | 30 jours glissants, horaire (167 stations) | 01/01/2025 au 06/11/2026 |

La demande « Piémont : temps réel pour les jours depuis le 01/01/2026 » n'est pas réalisable :
`api_realtime/data_pie` ne remonte pas au-delà de 3 jours, quel que soit `date_from`, et
`meteoidro` n'a aucune ligne après 2025. Seuls les 04, 05 et 06/12 ont été ajoutés (99 stations).
Pour combler ces trous, il faudrait une demande aux fournisseurs ou attendre la publication
validée annuelle.

### Recherche complémentaire et priorités

Comptes rendus depuis 2023 (observations du 13/10/2026) : France 24 635, Espagne 4 808,
Italie 2 837, Suisse 2 805, **Autriche 139, Slovénie 52**.

- **Lombardie** : vérifié aussi sur `i95f-5avh`, aucun de nos capteurs n'a de valeur du
  02/01 au 07/05/2026. En revanche le [formulaire de
  l'ARPA](https://www.arpalombardia.it/temi-ambientali/meteo-e-clima/form-richiesta-dati/) envoie par
  courriel les débits non validés (protégé par un CAPTCHA, à remplir à la main). Premier export reçu
  le 07/12 : 7 stations, 118 à 126 des 126 jours du trou, 08 et 09/05 identiques au temps réel à
  0,01 m³/s près. Les cinq exports sont intégrés (32 stations). Couverture partielle à la
  source : Chiavenna (2 jours), Orio Litta (70), la Certesa (89), Cene (96) ; les 28 autres ont au
  moins 100 des 126 jours. Démarche et courriels : `demandes-donnees-2026-12.md`.
- **Autriche et Slovénie** : trous non comblés, volontairement. Pour 0,6 % des comptes rendus,
  gratter les portails des Länder (fenêtres courtes d'après les recherches) ne se justifie pas.
  Proposition pour v14 : ne pas garder `ehyd` (aucune station ne passe `ACTIVE_SINCE`).

### Formulaires et clés d'API (second passage, 07/12)

- **Piémont : le trou 2026 peut se combler.** Le [formulaire
  journalier](https://webgis.arpa.piemonte.it/radar/open-scripts/richiesta_dati_gg_2024.php) donne
  les données depuis le 01/01/2025 (somme anti-spam, à remplir à la main). Stations par envoi :
  `demandes-donnees-2026-12.md`, §3. Débits dans le fichier : à vérifier sur le premier envoi.
- **Italie entière : [HIS-Central](https://www.hiscentral.isprambiente.gov.it/)** (ISPRA), portail
  national des observations journalières régionales, avec inscription et connexion par clé d'API ;
  présentation officielle annoncée le 15/12/2026. Contenu non vérifié : l'interrogation avec le
  jeton intégré au portail a été bloquée par le contrôle de l'assistant, et n'a pas été retentée.
- **Autriche** : [data.hydrographie.gv.at](https://data.hydrographie.gv.at/) ne contient que des
  PDF (annuaires, bulletins), pas de séries. Le paquet eHYD, daté du 07/12, s'arrête à 2023. Les
  portails des Länder lus servent quelques jours (Haute-Autriche 7, Basse-Autriche 3). Aucune clé
  ni formulaire trouvé : reste le courriel.
- **Slovénie** : pas d'API ni de clé trouvée ; l'archive publique s'arrête au 31/12/2024. Le
  formulaire de commande ARSO est payant.
- **Surfaces lombardes** : aucun tableau officiel par station trouvé.

### Piémont : premier export et contrôle des courbes (07/12, soir)

- Le formulaire envoie **les hauteurs d'eau seulement** (moyenne, minimum, maximum du jour, classe
  de fiabilité), pas les débits. `fetch_pieq.py` les convertit avec la courbe de tarage ; les jours
  incertains (classes `*` et `Y`) sont écartés. Les fichiers sont dans `pieq/export/<demande>/`.
- **Toutes les courbes ne sont pas utilisables.** Contrôle ajouté : appliquée aux hauteurs validées
  depuis 2024, la courbe doit redonner le débit validé à 10 % près (médiane, 30 jours au moins).
  21 stations échouent, dont Spineto Orco (163 % d'écart : lit instable) et Domodossola (aucun
  débit validé depuis 2022). **Les jours de temps réel de ces stations, gardés jusqu'ici, étaient
  douteux ou faux ; ils sont retirés.** Stations utilisables : 96 au lieu de 104.
- Envoi 1 : Candoglia, Tavagnasco, Susa via Mazzini, Pontemaglio, San Benigno et Borgone ont 2026
  (288 à 339 jours) ; Spineto et Domodossola restent sans.
- Envoi 2 : les 8 stations ont 2026 (240 à 340 jours, sauf Crescentino : 58 à la source). Stations
  utilisables : 97.
- Envois 3 à 5 : intégrés (Basaluzzo Orba absent du fichier reçu). **28 stations ont au moins 200
  jours de 2026**, soit 171 des 252 liaisons canyon-station piémontaises de `links-v14`. Serravalle
  Scrivia (144 jours sur 331) et Ponte di Nava (253 sur 333) perdent des basses eaux, sous le premier
  point de leur courbe ; aucune crue.
- `dataset-v14` (18 h 42) a été construit avant ce changement. Un lecteur côté serveur devra
  appliquer le même contrôle.
- Les courbes datent de 2025 au plus : une crue de 2026 qui déplace le lit n'est pas visible.

### Conséquences avant le test v14

- `river_gauges.usable` demande au moins 3 ans et un dernier jour ≥ 01/10/2025
  (`ACTIVE_SINCE`). Stations qui passent et ont une surface : `lomq` 32, `pieq` 97, `arsoq` 152,
  **`ehyd` 0**. Toute l'Autriche serait écartée sans une règle propre.
- `pieq` et `arsoq` passent cette règle grâce à quelques jours de temps réel, malgré un trou de
  11 à 23 mois.
- Comptes rendus avec un débit connu à l'entraînement : jusqu'à fin 2023 en Autriche, fin 2024 en
  Slovénie, fin 2025 au Piémont, jusqu'à aujourd'hui en Lombardie (exports compris). Un pli de test en
  2025 ou 2026 voit donc peu ou pas ces stations, alors que le serveur les aurait.
- La liaison demande aussi des extraits OSM : Italie (PBF déjà présent), Autriche et Slovénie
  (à télécharger chez Geofabrik).

## Sources et licences

| Source | Accès | Licence |
|---|---|---|
| Lombardie | Socrata `dati.lombardia.it` : `nf78-nj6b` (capteurs), `3iu8-z7xf` (≤ 2010), `rdbp-83r6` (2011-2020), `ujnt-2rtf` (2021-2025), `647i-nhxk` (temps réel) | IODL 2.0 (métadonnées du jeu), crédit « ARPA Lombardia » |
| Piémont | `utility.arpa.piemonte.it/meteoidro/` et `/api_realtime/` | CC BY 4.0 (`arpa.piemonte.it/note-legali`, lue le 07/12) |
| Autriche | paquet `gis.lfrz.gv.at/api/ehyd/messstellen/paket/ehyd_messstellen_all_owf.zip` ; couches `messstellen_owf` et `pegel_aktuell` | CC BY 4.0, « Datenquelle: ehyd.gv.at » : vu dans un résultat de recherche citant la fiche INSPIRE, **fiche non ouverte** |
| Slovénie | `vode.arso.gov.si/hidarhiv/` (CSV), `arso.gov.si/xml/vode/` et `/vode/podatki/amp/` | **aucune licence explicite trouvée** ; les publications ARSO demandent de citer « Vir: Agencija RS za okolje » |

Noms des rivières lombardes : OpenStreetMap (ODbL). MNT : Copernicus GLO-90.

GeoSphere Autriche n'a pas été utilisé pour les débits : l'eHYD les donne avec les surfaces.

## Qualité des surfaces

`gauge_areas.py --fill`, avec `--check` là où des surfaces officielles existent :

| Région | Stations comparées | Erreur médiane | À moins de 20 % | À moins d'un facteur 2 |
|---|---|---|---|---|
| Piémont | 133 | 1,5 % | 85 % | 91 % |
| Autriche | 603 | 2,3 % | 77 % | 85 % |
| Slovénie | 119 | 5 % | 66 % | 80 % |

**Slovénie** : surfaces officielles de la publication ARSO « Povratne dobe velikih in malih
pretokov » (novembre 2013, tableau 1), recopiées dans `scripts/debit_model/arso_station_areas.csv`
(`areaSource: "arso"`, 122 stations). 36 autres viennent du MNT simple (`areaSource: "dem"`), faux
d'un facteur 2 ou plus environ une fois sur cinq d'après la comparaison ci-dessus.

**Surfaces manquantes, reprises le 07/12** : `gauge_areas_burned.py` grave les rivières OSM dans le
MNT et accroche chaque station au cours d'eau qui porte son nom. Sur 113 stations slovènes de surface
connue : erreur médiane 3 %, 78 % à moins de 20 %, 94 % à moins d'un facteur 2 (contre 5 %, 66 % et
80 % sans). Pas fiable partout (Bevera à Molteno : 0,6 km²) : utilisé seulement pour les manquantes,
après contrôle des affluents et des stations voisines. Résultat dans `hand_station_areas.csv`,
appliqué par `hand_areas.py` (`areaSource: "dem-hand"`) : 5 en Lombardie, 7 en Slovénie.

Restent sans surface :
- Lombardie : Lura à Lainate (165 km² au relief, douteux : 5 l/s/km² seulement) ;
- Slovénie : 16 sources ou rivières karstiques (la table donne la surface du relief et une estimation
  par le bilan, à titre indicatif, non utilisées), un tunnel et un siphon ;
- Autriche : 10 canaux et dérivations, qui n'ont pas de bassin.

**Lombardie** : toujours **aucune surface officielle**. Les fiches de station du portail SIDRO
(deux ouvertes) n'en donnent pas, et le champ `AreaBacino` de son bilan hydrique est la surface
propre du tronçon, pas le bassin amont. Les 29 surfaces du MNT simple ne sont pas vérifiées ; la
méthode gravée s'en écarte de plus de 20 % pour Terdoppio à Gambolò (379 contre 108), la Certesa
(97 contre 70) et la Bevera.

`areaSource: "none"` demande à `gauge_areas.py --fill` de laisser la station sans surface.

## Détails par source

**Lombardie** (`fetch_lomq.py`)
- Moyenne journalière calculée par l'API ; jour en heure solaire (UTC+1). Codes de qualité gardés :
  mesures, calculs, estimations et interpolations (liste `GOOD_STATES`) ; jour gardé avec 75 % du
  nombre habituel de valeurs.
- Temps réel : valeurs `VA`, non validées. Aucun recouvrement avec le validé, donc pas de
  comparaison possible ; en 2026 plusieurs stations sont nettement sous leur médiane 2021-2025.
- 32 capteurs ont des jours en 2026. Arrêtés : Breggia à Cernobbio (19/12/2024), Lambro à Caslino
  d'Erba (25/11/2025) et à Costa Masnaga (31/12/2025).
- Le registre ne nomme pas les rivières : cours d'eau OSM nommé le plus proche à moins de 300 m
  (34 sur 35 ; commande d'extraction dans l'en-tête du script).

**Piémont** (`fetch_pieq.py`)
- Temps réel converti en débit par la dernière courbe de tarage publiée (`scale_deflusso`, celle de
  2025 pour presque toutes), sans extrapolation. `realtime-days.json` liste les jours ainsi
  obtenus.
- Contrôle de la méthode sur 2025 (niveau validé → courbe → comparaison au débit validé, 96
  stations) : erreur médiane 2 %, 90e centile des stations 27 % ; 3 % des jours hors courbe.
- Les jours de décembre 2026, eux, **ne sont pas vérifiables** (hauteurs temps réel brutes,
  courbe de l'année précédente) : sur 89 stations, 9 sont sous leur minimum de 2025 et 1 au-dessus
  de son maximum ; le Pô à Casale est à 854 m³/s pour une médiane 2025 de 124. À vérifier station
  par station avant tout usage en service.
- `superficie_bacino` arrive en texte (`"321.000"`) : converti ici. `fetch_arpa_piemonte.py` a le
  même défaut dans sa partie débits (`gauge_areas.py --fill` plante dessus), non corrigé.

**Autriche** (`fetch_ehyd.py`)
- Annuaire validé, un fichier par station ; surfaces `egarea05`. 14 stations s'arrêtent avant 2023.
- Pour la suite : les services des Länder publient leurs propres données récentes (non explorés),
  ou le serveur accumule les moyennes à partir de `pegel_aktuell`.

**Slovénie** (`fetch_arsoq.py`)
- Seules les 193 stations du flux ont une position : les stations fermées sont absentes.
  183 ont un débit.

## Reprendre

Les commandes sont dans l'en-tête de chaque script (`fetch_*.py` puis `gauge_areas.py --fill`).
Journaux :
`build/debit-model/{lomq,pieq,ehyd,arsoq}-{fetch,areas}.log`.

- Relancer `fetch_pieq.py` et `fetch_arsoq.py` ajoute les derniers jours du temps réel à ceux déjà
  gardés : à faire au moins tous les 3 jours (Piémont) et tous les 30 jours (Slovénie) pour ne plus
  creuser le trou.
- `fetch_lomq.py` ne retélécharge pas une série présente (supprimer `series/`), `fetch_ehyd.py`
  garde le paquet dans `raw/`.
- `fetch_pieq.py` et `fetch_arsoq.py` gardent l'historique dans `history/` : le supprimer pour
  prendre une nouvelle année validée.
- Les scripts réécrivent `sites.json` : relancer ensuite `gauge_areas.py --fill`.

## Vu en passant, hors de ce lot

La **pluie** lombarde (`build/debit-model/arpalom/`, utilisée par `dataset-v13f`) n'a aucun
pluviomètre avec au moins 20 jours en mars ou en avril 2026 : `pstb-pga6` s'arrête au 01/03/2026 et
`647i-nhxk` ne garde l'essentiel qu'à partir de mai.
