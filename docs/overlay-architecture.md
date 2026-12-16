# Overlay architecture

The runtime catalog (the Room `catalog.db` generated at build time, and the bundles the server publishes
between releases) merges the Descente-Canyon base with what the app adds. This page lists what is merged and from
where; it replaces the first design, which planned per-canyon overlay folders (`data-overlay/dc/<id>/`, merged by
`tools/overlay-merge`) and was never used.

## Sources

| Source | Where | Merged by |
| --- | --- | --- |
| `dc:*` canyons: the site's sheets | `offline-data/full/room-import/*.json` (scraped) | `scripts/app/generate_prepackaged_room_db.py` |
| `app:*` canyons: proposed in the app, approved by the operator (`server/README.md`, « Canyons proposés ») | `data-overlay/app-canyons.json`, written by `dcserver canyons export` | `generate_prepackaged_room_db.py --app-canyons` (APK build), and the server's catalog job, which merges it with its own database (the database wins; a canyon it hides stays out) |
| Reviewed passages from a canyon to the next one | `data-overlay/canyon-chains.json` (`scripts/app/canyon_chain_candidates.py` lists the pairs left to review after a new scrape) | `--canyon-chains` |
| Geographic points recovered for canyons whose site sheet lost them | `data-overlay/recovered-geo-points.json` | `--recovered-geo-points` |
| Watersheds | `watershed-results/` (latest world run + incremental runs) | `scripts/watersheds/export_room_import.py` into `room-import/watersheds.json` |

The Android app reads a single dataset and shows every canyon the same way.

## Identifiers

- `dc:<id>` keeps the id of the site.
- `app:<id>` ids are allocated by the server from `1000000`, above the highest id of the repository copy.

## `app:*` canyons

A complete sheet with the fields of a site sheet (no photo, no flow report, no watershed yet). They enter the
catalog with `sourceType = APP`, `sourceKey = app:<id>` and no site URL. Their reference copy is the server's
database (proposals, review, revisions); the repository file is the published snapshot the APK embeds.

## Updates between releases

The server publishes per-canyon bundles (`server/README.md`); a proposal reviewed in the admin tool reaches the
phones without an app release.

## Not used any more

`tools/overlay-merge`, `data-overlay/dc/`, `data-overlay/app-canyons/`, `data-overlay/examples/` and
`data-overlay/schemas/` belong to the first design above and have no consumer.
