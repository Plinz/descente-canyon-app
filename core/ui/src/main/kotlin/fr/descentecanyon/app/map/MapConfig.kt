package fr.descentecanyon.app.map

import androidx.compose.runtime.compositionLocalOf

/** OpenTopoMap raster tiles, online only (their terms forbid keeping them for offline use). */
const val MAP_STYLE_URI = "asset://map/opentopomap_style.json"

/**
 * The app's topo style on the tiles of its own server (scripts/map/build_topo_style.py, generated at
 * build time with the server's address): the maps use it once the server says its tiles are built,
 * and areas of it can be kept on the phone ([fr.descentecanyon.app.domain.repository.OfflineMapRepository]).
 */
const val MAP_TOPO_STYLE_URI = "asset://map/topo_style.json"

/** Style of the maps of the screens below; the app provides [MAP_TOPO_STYLE_URI] when the server's tiles are there. */
val LocalMapStyleUri = compositionLocalOf { MAP_STYLE_URI }
