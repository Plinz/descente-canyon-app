# Debit model v3 (hydrological state + ordinal CatBoost averaged with a network)

Production pipeline of the debit prediction embedded in the app (`modele_statistique/`).
Design notes and evaluation: `docs/debit-prediction-model.md`.

The virtualenv needs CatBoost and PyTorch (CPU build) for training; the app ships neither (Kotlin
evaluators of both formats).

## Pipeline

Run from the repository root with the project virtualenv.

```bash
# 1. Observations: rescrape every canyon (manual overrides applied), new HTML cache directory
.venv/bin/python scripts/debits/build_observation_dataset.py --all \
  --output-dir build/debit-pipeline/descente-refresh-YYYY-MM-DD \
  --html-cache-dir build/debit-pipeline/cache/debit-html-YYYY-MM-DD --workers 3
#    then point DEFAULT_OBSERVATIONS / DEFAULT_HISTORY_OBSERVATIONS of build_dataset.py to it.
#    Canyons that became forbidden publish no report any more: their previous reports are restored
#    from DEFAULT_ARCHIVED_* (keep the previous scrape).

# 2. Weather store: ERA5 daily (precipitation, mean temperature) per weather target.
.venv/bin/python scripts/debit_model/weather_store.py \
  --output build/debit-model/weather/era5_daily_base.npz            # converts the legacy archive cache
.venv/bin/python scripts/debit_model/fetch_era5_gap.py \
  --targets-path build/debit-pipeline/weather-planning/weather_targets.jsonl \
  --target-ids-path <ids.txt> --start <YYYY-MM-DD> --end <YYYY-MM-DD> \
  --output-dir build/debit-pipeline/era5-gap-<name>                 # extends the record (resumable)
.venv/bin/python scripts/debit_model/weather_store.py \
  --base-store build/debit-model/weather/era5_daily_base.npz \
  --gap-dir build/debit-pipeline/era5-gap-<name> \
  --output build/debit-model/weather/era5_daily.npz

#    After a watershed change (room-import watersheds.json): weather targets at the new bbox
#    centres (the app's weather point), ERA5 series derived from the same ERA5 cell, then the
#    static source (catalog + watersheds + descriptors of the world and overlay packages).
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/update_weather_targets.py \
  --output-targets build/debit-pipeline/weather-planning-YYYY-MM-DD/weather_targets.jsonl \
  --output-store build/debit-model/weather/era5_daily-YYYY-MM-DD.npz
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/build_static_source.py \
  --output build/debit-model/source/canyon_static_descriptors-YYYY-MM-DD.json
#    then point DEFAULT_TARGETS / DEFAULT_WEATHER / DEFAULT_STATIC of build_dataset.py (and the
#    --targets / --weather defaults of export_app_assets.py) to them.

# 3. Real-time sources (open data, no key): Météo-France daily climatology and MeteoSwiss OGD
.venv/bin/python scripts/debit_model/fetch_meteofrance.py                      # RR-T-Vent, all departments
.venv/bin/python scripts/debit_model/fetch_meteoswiss.py                       # stations within 25 km
#    River gauges on the canyons' streams (Hub'Eau QmnJ for French canyons, SAIH Ebro daily means
#    for Spanish ones): OpenStreetMap waterways of France and Spain extracted once (see
#    osm_waterways.py), Hub'Eau sites + series, SAIH Ebro gauges + series (needs the SAIH Ebro
#    account: SAIH_USER / SAIH_PASSWORD or --env-file; ~10 min, with --rain its rain gauges too,
#    ~20 min more), then the links
.venv/bin/python scripts/debit_model/fetch_hubeau.py                           # sites + daily series
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_saih.py --env-file .env-dc --rain
#    Swiss federal gauges (BAFU, open GraphQL; areas from CAMELS-CH, else computed from the DEM)
#    and the Catalan internal basins (ACA, no area given: computed from the DEM)
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_bafu.py --camels <CAMELS-CH dir>
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_aca.py
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/gauge_areas.py --sites build/debit-model/aca/sites.json \
    --work-dir build/debit-model/gauge-areas/catalonia --output build/debit-model/aca/dem-areas.json --fill \
    --series-dir build/debit-model/aca/series
#    Piedmont rain gauges (ARPA Piemonte, open data; read with the other rain gauges as ARPAP_<point>)
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_arpa_piemonte.py --no-flow
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/link_river_gauges.py --max-ratio 2000

# 4. Dataset (time, static, weather/hydro, neighbour reports, rain gauges + copies lagged by 1 to
#    4 days for the J+1/J+2 and J+3/J+4 models, including what is measured since the canyon's last report; ~4 min)
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/build_dataset.py

# 5. Honest walk-forward evaluation (J0, J+1/J+2 and J+3/J+4 models per test period: CatBoost + 3
#    network seeds each, ~20 min per model and fold; --models for some of them)
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/train.py walkforward --output-dir build/debit-model/walkforward-v4

# 6. Final models on all rows + decision thresholds from out-of-fold predictions
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/train.py final --walkforward-dir build/debit-model/walkforward-v4 --output-dir build/debit-model/final-v4

# 7. App assets (model.trees, model.mlp, model_horizon.*, model_later.*, lookups, canyon_reliability.json from the
#    walk-forward predictions...), CatBoost parity check and golden vectors
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_app_assets.py --final-dir build/debit-model/final-v4 --walkforward-dir build/debit-model/walkforward-v4
#    River gauges read by the server (links, climatology, report-day flows, what the app shows)
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_river_gauges.py --dataset-dir build/debit-model/dataset
#    Rain gauge networks read by the server (SAIH Ebro, ARPAP, XEMA...: signals, last 60 days)
PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_rain_networks.py \
    --rain-cache build/debit-model/meteofrance-cache/rain_stations_v14e.pkl
bash gradlew :core:data:testDebugUnitTest --tests '*DebitFeatureBuilderGoldenTest*'
```

## Modules

| File | Role |
| --- | --- |
| `hydro.py` | Snow (5 elevation bands) + GR4J production store + linear reservoirs 1–90 days. |
| `features.py` | Feature contract (`FEATURE_NAMES`), static/hydro/history feature functions. |
| `history.py` | Causal canyon history and massif/region priors for training rows. |
| `build_dataset.py` | Builds `build/debit-model/dataset/`. |
| `update_weather_targets.py` | Moves weather targets to the current watershed bbox centres, ERA5 series from the same cell. |
| `build_static_source.py` | Static per-canyon source: catalog, watersheds, descriptors of the world and overlay packages. |
| `neighbors.py` | Recent reports of canyons within 30 km (site "derniers débits" day grid). |
| `meteofrance.py`, `meteoswiss.py` | Rain gauges within 25 km (Météo-France + MeteoSwiss + SAIH Ebro + ARPA Piemonte networks; SAIH quality filter against the closest SAIH gauges). |
| `experiment.py`, `providers.py` | A/B harness for candidate sources and parameters (2 folds). |
| `river_gauges.py` | Discharge of a gauge on the canyon's own stream (Hub'Eau, SAIH Ebro) as features (`rg*`), shared by the dataset and the runtime path. |
| `fetch_saih.py` | SAIH Ebro river gauges (Ebro basin): daily means since 2000 from the account's "Datos a la carta", positions, live signal codes, basin areas from the CEDEX Anuario de Aforos; with `--rain`, its rain gauges (rain of the local day since 2004). |
| `export_rain_networks.py` | Writes `modele_statistique/<network>_rain.json` (the rain gauges of the lookups for every network the server reads itself: the network's site fields, last 60 days). |
| `osm_waterways.py`, `osm_waterways.ini` | OpenStreetMap waterway network (GDAL extract): snapping and walking downstream. |
| `link_river_gauges.py` | Links canyons to a gauge downstream on the network or inside their catchment, network by network (Hub'Eau France and Réunion, SAIH Ebro, BAFU, ACA; a canyon keeps the first network that links it), with the agreement of the reports. |
| `export_river_gauges.py` | Writes `modele_statistique/river_gauges.json` (links, climatology, flows of the report days, what the app shows), read by the server. |
| `fetch_hubeau.py` | Hub'Eau sites and daily series (`QmnJ`). |
| `fetch_bafu.py` | Swiss federal gauges (BAFU GraphQL, anonymous): stations in service, daily means since 2000 by Swiss local day, CAMELS-CH basin areas. |
| `fetch_aca.py` | Catalan internal basin gauges (ACA, Socrata `hprm-xuw7`): daily discharge since 2000, the station's longest variable. |
| `fetch_arpa_piemonte.py` | Piedmont rain gauges (daily `ptot`, local day) and river gauges (validated history only, up to the end of last year). |
| `gauge_areas.py` | Basin area of gauges that have none, from the Copernicus GLO-90 DEM (WhiteboxTools D8; 3 % median error on 198 BAFU gauges); `--fill` writes them into a `sites.json`. |
| `http_json.py` | JSON over HTTP with retries for the `fetch_*.py` scripts. |
| `gauges.py`, `snow.py` | Tested and rejected sources (Hub'Eau discharge by nearest gauge, snow depth). |
| `label_quality.py` | Message-only high-flow reports (fire closures, works...) excluded from labels/history. |
| `validate_recent.py` | Replays the exported app assets on reports published after training. |
| `evaluation.py` | Cumulative ordinal decision rule, threshold tuning, metrics. |
| `train.py` | Walk-forward evaluation and final fit. |
| `runtime_reference.py` | Single-prediction replica of the app path (golden vectors). |
| `export_app_assets.py` | Writes `modele_statistique/` (with `canyon_reliability.json`: per-canyon walk-forward record of what the app shows) and `modele_statistique/golden_vectors.json` (checked by `server/tests/test_predictions_model.py`). |
| `tree_model.py` | Compact oblivious-tree format of the CatBoost models (`*.trees`, read by `ObliviousTreeModel.kt`); `export` converts final models alone. |
| `network.py` | Network averaged with CatBoost: training (PyTorch), format `*.mlp` read by `NeuralNetworkModel.kt`, numpy reference. |

## Contract with the app

`DebitHydroModel.kt` and `DebitFeatureBuilder.kt` are line-by-line ports of `hydro.py` and
`features.py`, and `DebitReportQuality.kt` of `label_quality.py`. Any change to a constant, a feature or the decision rule must be made on both sides
and the golden vectors regenerated; `DebitFeatureBuilderGoldenTest` fails otherwise. The golden
probabilities are those of the shipped average (CatBoost + `Network.predict_proba`, the reference of
`NeuralNetworkModel.kt`).

Rules that keep training and runtime identical:

* weather is ERA5 (`models=era5`) for the past and ECMWF IFS 0.25° (`models=ecmwf_ifs025`) for the
  last days and the forecast — never Open-Meteo `best_match`, whose sharper convective peaks are
  outside the training distribution;
* every feature only uses reports dated strictly before the target day, and for J+h before
  J - (h - 1) (today's own reports are known for the days after, `runtime_reference.report_lag`); massif/region priors in training are causal (never
  leave-one-out: it leaks the label);
* the app completes the saved debit list with the canyon's own cells of the site's day grid on the
  days it lacks (`runtime_reference.with_grid_cells`, `DebitFeatureBuilder.withGridCells`);
* the hydrological model always runs on the 400-day window ending on the target day from the same
  initial state.
