"""Writes the app's topo map style (MapLibre style JSON) for the tiles of the app's server.

Sources (all under --tiles-url):
  base/{z}/{x}/{y}.pbf      Protomaps basemap v4 schema, planet z0-9 (drawn at every zoom, overzoomed past 9)
  detail/{z}/{x}/{y}.pbf    same schema, z10-15, only around the canyons
  terrain/{z}/{x}/{y}.webp  Mapterhorn terrarium DEM, 512 px, z0-12 (hillshade)
  contours/{z}/{x}/{y}.pbf  contour lines c100 (z10+) / c50 (z12+) / c10 (z14) with "ele", z10-14
  extras/{z}/{x}/{y}.pbf    points of the detail tiles copied into z12-14 (peaks, hamlets, huts, springs...)

Outside the canyon zones the detail tiles are missing: the base source, overzoomed, still shows land, water, main
roads and places there. Inside the zones the detail land fill is opaque and hides the base layers drawn under it.

Usage: build_topo_style.py --tiles-url https://dc-app.fr/tiles --output app/.../topo_style.json
(run by the app's generateMapStyle task; an empty --tiles-url removes the output)
"""
import argparse
import json
from pathlib import Path

GLYPHS = "asset://map/glyphs/{fontstack}/{range}.pbf"
SPRITE = "asset://map/sprites/topo"
REGULAR = ["Noto Sans Regular"]
MEDIUM = ["Noto Sans Medium"]
ITALIC = ["Noto Sans Italic"]

BACKGROUND = "#e8e4da"
EARTH = "#f7f4ec"
WATER = "#a9d3ea"
WATER_LINE = "#4f9fd4"
WATER_TEXT = "#2b6a99"
HALO = "rgba(255,255,255,0.88)"
PATH = "#d0321e"
TRACK = "#8b5e2b"
CONTOUR = "#c2a27a"
CONTOUR_INDEX = "#a27a49"
CONTOUR_TEXT = "#8f6a3c"
BUILDING = "#a99f94"
BUILDING_LINE = "#8d8378"
TEXT = "#3d3730"
TEXT_SOFT = "#5f564c"

OSM_ATTRIBUTION = '<a href="https://www.openstreetmap.org/copyright">© OpenStreetMap</a> · <a href="https://protomaps.com">Protomaps</a>'
TERRAIN_ATTRIBUTION = '<a href="https://mapterhorn.com/attribution">Relief : Mapterhorn</a>'


def interp(*stops, base=1.0):
    expr = ["interpolate", ["exponential", base] if base != 1.0 else ["linear"], ["zoom"]]
    for z, v in stops:
        expr += [z, v]
    return expr


def kind_in(*kinds):
    return ["in", ["get", "kind"], ["literal", list(kinds)]]


def detail_in(*kinds):
    return ["in", ["coalesce", ["get", "kind_detail"], ""], ["literal", list(kinds)]]


def is_polygon():
    return ["==", ["geometry-type"], "Polygon"]


def is_line():
    return ["==", ["geometry-type"], "LineString"]


def is_point():
    return ["==", ["geometry-type"], "Point"]


def all_of(*conds):
    return ["all", *conds]


def name_field():
    return ["coalesce", ["get", "name"], ""]


LANDUSE = [
    ("farm", ("farmland", "orchard", "vineyard", "allotments", "farmyard"), "#f3efdc"),
    ("grass", ("grassland", "meadow", "grass", "village_green", "park", "recreation_ground", "garden", "golf_course", "dog_park"), "#edf2da"),
    ("scrub", ("scrub", "heath"), "#dfe9c6"),
    ("forest", ("forest", "wood"), "#cfe3b8"),
    ("rock", ("bare_rock", "scree", "rock", "quarry"), "#e7e2d8"),
    ("sand", ("sand", "beach"), "#f2e8c4"),
    ("wetland", ("wetland",), "#d9ece6"),
    ("glacier", ("glacier",), "#eaf5fb"),
    ("urban", ("residential", "commercial", "retail", "pedestrian", "school", "kindergarten", "college", "university", "hospital"), "#ede5dd"),
    ("industrial", ("industrial", "railway", "military", "landfill", "construction", "aerodrome", "runway", "dam", "pier", "platform"), "#e6e1de"),
    ("cemetery", ("cemetery",), "#dde5d2"),
    ("pitch", ("pitch", "playground", "zoo"), "#e3ecd6"),
]


def fills(src):
    """Land, land use and water areas."""
    layers = [
        {"id": f"{src}-earth", "type": "fill", "source": src, "source-layer": "earth",
         "filter": is_polygon(), "paint": {"fill-color": EARTH}},
    ]
    for name, kinds, color in LANDUSE:
        layers.append({"id": f"{src}-landuse-{name}", "type": "fill", "source": src, "source-layer": "landuse",
                       "filter": kind_in(*kinds), "paint": {"fill-color": color, "fill-antialias": False}})
    layers.append({"id": f"{src}-landuse-forest-edge", "type": "line", "source": src, "source-layer": "landuse",
                   "minzoom": 13, "filter": kind_in("forest", "wood"),
                   "paint": {"line-color": "#a9c991", "line-width": 0.5}})
    layers.append({"id": f"{src}-water", "type": "fill", "source": src, "source-layer": "water",
                   "filter": is_polygon(), "paint": {"fill-color": WATER}})
    return layers


def road_width(kind_stops):
    return interp(*kind_stops, base=1.6)


ROADS = [
    # id, filter, min zoom, casing colour, fill colour, width stops (fill)
    ("service", all_of(["==", ["get", "kind"], "minor_road"], detail_in("service", "driveway", "alley", "parking_aisle")), 14,
     "#bdb5ab", "#ffffff", ((14, 0.8), (16, 2.5), (18, 6))),
    ("minor", all_of(["==", ["get", "kind"], "minor_road"], ["!", detail_in("service", "driveway", "alley", "parking_aisle")]), 11,
     "#b1a89d", "#ffffff", ((11, 0.4), (13, 1.2), (15, 3), (18, 9))),
    ("tertiary", all_of(["==", ["get", "kind"], "major_road"], detail_in("tertiary", "tertiary_link")), 9,
     "#a89e92", "#fffbea", ((9, 0.5), (12, 1.5), (15, 4), (18, 12))),
    ("secondary", all_of(["==", ["get", "kind"], "major_road"], detail_in("secondary", "secondary_link")), 8,
     "#b8963e", "#f9d77f", ((8, 0.6), (12, 2), (15, 5), (18, 14))),
    ("primary", all_of(["==", ["get", "kind"], "major_road"], ["!", detail_in("tertiary", "tertiary_link", "secondary", "secondary_link")]), 6,
     "#b06a2c", "#f3aa5f", ((6, 0.5), (10, 1.6), (13, 3), (15, 6), (18, 16))),
    ("highway", ["==", ["get", "kind"], "highway"], 5,
     "#a24f2c", "#e8835c", ((5, 0.6), (10, 2), (13, 3.5), (15, 7), (18, 18))),
]


def roads(src):
    layers = []
    tunnel = ["==", ["get", "is_tunnel"], True]
    for rid, flt, minzoom, casing, fill, stops in ROADS:
        width = road_width(stops)
        casing_width = road_width(tuple((z, w + (0.6 if z < 12 else 1.4)) for z, w in stops))
        layers.append({"id": f"{src}-road-{rid}-casing", "type": "line", "source": src, "source-layer": "roads",
                       "minzoom": max(minzoom, 11) if rid in ("minor", "service") else max(minzoom, 9), "filter": flt,
                       "layout": {"line-cap": "round", "line-join": "round"},
                       "paint": {"line-color": casing, "line-width": casing_width,
                                 "line-opacity": ["case", tunnel, 0.4, 1.0]}})
    for rid, flt, minzoom, casing, fill, stops in ROADS:
        layers.append({"id": f"{src}-road-{rid}", "type": "line", "source": src, "source-layer": "roads",
                       "minzoom": minzoom, "filter": flt, "layout": {"line-cap": "round", "line-join": "round"},
                       "paint": {"line-color": ["case", tunnel, "#f4f1ea", fill], "line-width": road_width(stops)}})
    return layers


def paths(src):
    path_kinds = detail_in("path", "footway", "bridleway", "cycleway")
    return [
        {"id": f"{src}-path-track", "type": "line", "source": src, "source-layer": "roads", "minzoom": 12,
         "filter": all_of(["==", ["get", "kind"], "path"], detail_in("track")),
         "paint": {"line-color": TRACK, "line-width": interp((12, 0.9), (14, 1.5), (17, 2.6)),
                   "line-dasharray": [3, 1.5]}},
        {"id": f"{src}-path-path", "type": "line", "source": src, "source-layer": "roads", "minzoom": 12,
         "filter": all_of(["==", ["get", "kind"], "path"], path_kinds),
         "paint": {"line-color": PATH, "line-width": interp((12, 0.9), (14, 1.5), (17, 2.6)),
                   "line-dasharray": [2, 1.2]}},
        {"id": f"{src}-path-steps", "type": "line", "source": src, "source-layer": "roads", "minzoom": 14,
         "filter": all_of(["==", ["get", "kind"], "path"], detail_in("steps")),
         "paint": {"line-color": PATH, "line-width": interp((14, 1.6), (17, 3.5)), "line-dasharray": [0.5, 0.5]}},
        {"id": f"{src}-path-pedestrian", "type": "line", "source": src, "source-layer": "roads", "minzoom": 14,
         "filter": all_of(["==", ["get", "kind"], "path"], detail_in("pedestrian")),
         "paint": {"line-color": "#ffffff", "line-width": interp((14, 1.5), (17, 5))}},
        {"id": f"{src}-via-ferrata", "type": "line", "source": src, "source-layer": "roads", "minzoom": 13,
         "filter": all_of(["==", ["get", "kind"], "other"], detail_in("via_ferrata", "ladder")),
         "paint": {"line-color": "#2f2420", "line-width": interp((13, 1.2), (17, 2.4)), "line-dasharray": [1, 1]}},
        {"id": f"{src}-aerialway", "type": "line", "source": src, "source-layer": "roads", "minzoom": 12,
         "filter": ["==", ["get", "kind"], "aerialway"],
         "paint": {"line-color": "#3a3a3a", "line-width": interp((12, 0.7), (16, 1.4))}},
        {"id": f"{src}-rail", "type": "line", "source": src, "source-layer": "roads", "minzoom": 9,
         "filter": all_of(["==", ["get", "kind"], "rail"], ["!", detail_in("disused", "turntable", "traverser", "miniature")]),
         "paint": {"line-color": "#857f78", "line-width": interp((9, 0.8), (14, 2), (17, 3.5))}},
        {"id": f"{src}-rail-dash", "type": "line", "source": src, "source-layer": "roads", "minzoom": 12,
         "filter": all_of(["==", ["get", "kind"], "rail"], ["!", detail_in("disused", "turntable", "traverser", "miniature")]),
         "paint": {"line-color": "#ffffff", "line-width": interp((12, 0.4), (14, 1), (17, 2)), "line-dasharray": [3, 3]}},
        {"id": f"{src}-ferry", "type": "line", "source": src, "source-layer": "roads", "minzoom": 9,
         "filter": ["==", ["get", "kind"], "ferry"],
         "paint": {"line-color": "#5b8fb8", "line-width": 1, "line-dasharray": [3, 2]}},
    ]


def water_lines(src):
    return [
        {"id": f"{src}-water-ditch", "type": "line", "source": src, "source-layer": "water", "minzoom": 14,
         "filter": all_of(is_line(), kind_in("ditch", "drain", "canal")),
         "paint": {"line-color": WATER_LINE, "line-width": interp((14, 0.5), (17, 1.5)), "line-opacity": 0.8}},
        {"id": f"{src}-water-stream", "type": "line", "source": src, "source-layer": "water", "minzoom": 11,
         "filter": all_of(is_line(), kind_in("stream")),
         "layout": {"line-cap": "round", "line-join": "round"},
         "paint": {"line-color": WATER_LINE, "line-width": interp((11, 0.5), (13, 0.9), (15, 1.5), (17, 2.6))}},
        {"id": f"{src}-water-river", "type": "line", "source": src, "source-layer": "water", "minzoom": 7,
         "filter": all_of(is_line(), kind_in("river")),
         "layout": {"line-cap": "round", "line-join": "round"},
         "paint": {"line-color": WATER_LINE, "line-width": interp((7, 0.6), (11, 1.3), (14, 2.4), (17, 5))}},
    ]


def cliffs(src):
    cliff = all_of(is_line(), ["==", ["get", "kind"], "cliff"])
    return [
        {"id": f"{src}-cliff", "type": "line", "source": src, "source-layer": "earth", "minzoom": 12, "filter": cliff,
         "paint": {"line-color": "#5b4f43", "line-width": interp((12, 0.7), (15, 1.3), (17, 2))}},
        {"id": f"{src}-cliff-ticks", "type": "line", "source": src, "source-layer": "earth", "minzoom": 13, "filter": cliff,
         "paint": {"line-color": "#5b4f43", "line-width": interp((13, 2.6), (15, 4), (17, 6)),
                   "line-offset": interp((13, 1.5), (15, 2.3), (17, 3.4)), "line-dasharray": [0.35, 0.65]}},
    ]


def buildings(src):
    return [
        {"id": f"{src}-building", "type": "fill", "source": src, "source-layer": "buildings", "minzoom": 13,
         "filter": kind_in("building", "building_part"),
         "paint": {"fill-color": BUILDING, "fill-outline-color": BUILDING_LINE,
                   "fill-opacity": interp((13, 0.7), (15, 1.0))}},
    ]


def boundaries(src):
    return [
        {"id": f"{src}-boundary-region", "type": "line", "source": src, "source-layer": "boundaries", "minzoom": 5,
         "filter": kind_in("region"),
         "paint": {"line-color": "#a48fba", "line-width": interp((5, 0.5), (12, 1.2)), "line-dasharray": [3, 2]}},
        {"id": f"{src}-boundary-country", "type": "line", "source": src, "source-layer": "boundaries",
         "filter": kind_in("country"),
         "paint": {"line-color": "#8b6aa8", "line-width": interp((3, 0.6), (10, 1.6), (15, 2.6)), "line-dasharray": [4, 2]}},
    ]


def protected_areas(src):
    return [
        {"id": f"{src}-protected", "type": "line", "source": src, "source-layer": "landuse", "minzoom": 9,
         "filter": kind_in("national_park", "nature_reserve", "protected_area"),
         "paint": {"line-color": "#5d9b4d", "line-width": interp((9, 0.8), (14, 1.8)), "line-opacity": 0.55,
                   "line-dasharray": [3, 2]}},
    ]


def text_paint(color=TEXT, halo=HALO, width=1.3):
    return {"text-color": color, "text-halo-color": halo, "text-halo-width": width, "text-halo-blur": 0.3}


def water_labels(src):
    return [
        {"id": f"{src}-label-water-line", "type": "symbol", "source": src, "source-layer": "water", "minzoom": 11,
         "filter": all_of(is_line(), kind_in("river", "stream", "canal"), ["has", "name"],
                          ["any", ["==", ["get", "kind"], "river"], [">=", ["zoom"], 13]]),
         "layout": {"symbol-placement": "line", "text-field": name_field(), "text-font": ITALIC,
                    "text-size": interp((11, 10), (15, 11.5), (17, 13)), "symbol-spacing": 220, "text-max-angle": 60,
                    "text-letter-spacing": 0.03, "text-padding": 1},
         "paint": text_paint(WATER_TEXT)},
        {"id": f"{src}-label-water-area", "type": "symbol", "source": src, "source-layer": "pois", "minzoom": 11,
         "filter": all_of(kind_in("water"), ["has", "name"], [">=", ["zoom"], ["-", ["get", "min_zoom"], 1]]),
         "layout": {"text-field": name_field(), "text-font": ITALIC, "text-size": interp((11, 10), (15, 12.5)),
                    "text-max-width": 8},
         "paint": text_paint(WATER_TEXT)},
    ]


def road_labels(src):
    return [
        {"id": f"{src}-label-road", "type": "symbol", "source": src, "source-layer": "roads", "minzoom": 13,
         "filter": all_of(kind_in("highway", "major_road", "minor_road"), ["has", "name"]),
         "layout": {"symbol-placement": "line", "text-field": name_field(), "text-font": REGULAR,
                    "text-size": interp((13, 9.5), (16, 11.5)), "symbol-spacing": 350, "text-max-angle": 30},
         "paint": text_paint(TEXT_SOFT)},
        {"id": f"{src}-label-path", "type": "symbol", "source": src, "source-layer": "roads", "minzoom": 15,
         "filter": all_of(["==", ["get", "kind"], "path"], ["has", "name"]),
         "layout": {"symbol-placement": "line", "text-field": name_field(), "text-font": ITALIC,
                    "text-size": interp((15, 9.5), (17, 11)), "symbol-spacing": 350, "text-max-angle": 30},
         "paint": text_paint("#8f3324")},
    ]


def poi_layer(src, lid, kinds, icon, minzoom, label_minzoom, color, size=1.0, sort=50, label=True):
    text = ["step", ["zoom"], "", label_minzoom, name_field()] if label else ""
    return {"id": f"{src}-poi-{lid}", "type": "symbol", "source": src, "source-layer": "pois", "minzoom": minzoom,
            "filter": kind_in(*kinds),
            "layout": {"icon-image": icon, "icon-size": interp((minzoom, 0.8 * size), (17, 1.1 * size)),
                       "text-field": text, "text-font": REGULAR, "text-size": interp((14, 10), (17, 11.5)),
                       "text-anchor": "top", "text-offset": [0, 0.75], "text-max-width": 7, "text-optional": True,
                       "symbol-sort-key": sort, "icon-padding": 1},
            "paint": text_paint(color)}


def pois(src):
    elevation = ["to-string", ["round", ["get", "elevation"]]]
    peak_text = ["case",
                 ["all", ["has", "name"], ["has", "elevation"]],
                 ["format", ["get", "name"], {}, "\n", {}, elevation, {"font-scale": 0.85}],
                 ["has", "name"], ["get", "name"],
                 ["has", "elevation"], elevation, ""]
    return [
        {"id": f"{src}-poi-peak", "type": "symbol", "source": src, "source-layer": "pois", "minzoom": 12,
         "filter": kind_in("peak", "volcano"),
         "layout": {"icon-image": "peak", "icon-size": interp((12, 0.7), (15, 0.9), (17, 1.0)),
                    "text-field": peak_text, "text-font": MEDIUM, "text-size": interp((12, 9.5), (15, 11), (17, 12)),
                    "text-anchor": "top", "text-offset": [0, 0.6], "text-max-width": 8, "text-optional": True,
                    "symbol-sort-key": ["-", 10000, ["coalesce", ["get", "elevation"], 0]]},
         "paint": text_paint("#4b3825")},
        poi_layer(src, "saddle", ("saddle",), "saddle", 13, 14, "#4b3825", sort=20000),
        poi_layer(src, "hut", ("alpine_hut", "wilderness_hut"), "alpine_hut", 13, 14, "#7a3320", sort=15000),
        poi_layer(src, "shelter", ("shelter",), "shelter", 13, 15, "#7a3320", sort=21000),
        poi_layer(src, "spring", ("spring",), "spring", 13, 15, WATER_TEXT, sort=22000),
        poi_layer(src, "cave", ("cave_entrance",), "cave_entrance", 13, 15, TEXT, sort=22500),
        poi_layer(src, "camp", ("camp_site",), "camp_site", 13, 15, "#3e6e34", sort=23000),
        poi_layer(src, "viewpoint", ("viewpoint",), "viewpoint", 14, 16, "#4b3825", sort=24000),
        poi_layer(src, "parking", ("parking",), "parking", 15, 99, TEXT, size=0.9, sort=25000, label=False),
        poi_layer(src, "worship", ("place_of_worship", "wayside_shrine", "wayside_cross"), "place_of_worship", 15, 16, TEXT,
                  size=0.85, sort=26000),
        poi_layer(src, "ruins", ("ruins",), "ruins", 15, 16, TEXT, size=0.85, sort=27000),
        poi_layer(src, "water", ("drinking_water", "watering_place", "fountain"), "drinking_water", 15, 99, WATER_TEXT,
                  size=0.8, sort=28000, label=False),
    ]


def places(src):
    shown = [">=", ["+", ["zoom"], 0.5], ["coalesce", ["get", "min_zoom"], 0]]
    return [
        {"id": f"{src}-place-minor", "type": "symbol", "source": src, "source-layer": "places", "minzoom": 12,
         "filter": all_of(shown, ["any", ["==", ["get", "kind"], "neighbourhood"],
                                  detail_in("hamlet", "locality", "isolated_dwelling", "farm", "neighbourhood", "suburb")]),
         "layout": {"text-field": name_field(), "text-font": ITALIC,
                    "text-size": interp((12, 9.5), (15, 11.5)), "text-max-width": 7,
                    "symbol-sort-key": ["coalesce", ["get", "sort_key"], 500]},
         "paint": text_paint(TEXT_SOFT)},
        {"id": f"{src}-place-village", "type": "symbol", "source": src, "source-layer": "places", "minzoom": 9,
         "filter": all_of(shown, ["==", ["get", "kind"], "locality"], detail_in("village")),
         "layout": {"text-field": name_field(), "text-font": MEDIUM, "text-size": interp((9, 10), (13, 12.5), (16, 14)),
                    "text-max-width": 7, "symbol-sort-key": ["coalesce", ["get", "sort_key"], 300]},
         "paint": text_paint(TEXT)},
        {"id": f"{src}-place-town", "type": "symbol", "source": src, "source-layer": "places", "minzoom": 3,
         "filter": all_of(shown, ["==", ["get", "kind"], "locality"], ["!", detail_in(
             "village", "hamlet", "locality", "isolated_dwelling", "farm", "neighbourhood", "suburb")]),
         "layout": {"text-field": name_field(), "text-font": MEDIUM,
                    "text-size": ["interpolate", ["linear"], ["zoom"],
                                  3, ["case", [">=", ["get", "population_rank"], 12], 11, 9.5],
                                  6, ["case", [">=", ["get", "population_rank"], 10], 12.5, 10.5],
                                  12, ["case", [">=", ["get", "population_rank"], 10], 17, 14]],
                    "text-max-width": 7, "symbol-sort-key": ["coalesce", ["get", "sort_key"], 100]},
         "paint": text_paint("#2c2722", width=1.6)},
        {"id": f"{src}-place-region", "type": "symbol", "source": src, "source-layer": "places", "minzoom": 5, "maxzoom": 9,
         "filter": ["==", ["get", "kind"], "region"],
         "layout": {"text-field": ["coalesce", ["get", "name:fr"], ["get", "name"]], "text-font": ITALIC,
                    "text-size": interp((5, 10), (8, 12)), "text-transform": "uppercase", "text-letter-spacing": 0.08,
                    "text-max-width": 8},
         "paint": text_paint("#8a7d9a")},
        {"id": f"{src}-place-country", "type": "symbol", "source": src, "source-layer": "places", "maxzoom": 8,
         "filter": ["==", ["get", "kind"], "country"],
         "layout": {"text-field": ["coalesce", ["get", "name:fr"], ["get", "name"]], "text-font": MEDIUM,
                    "text-size": interp((2, 10), (6, 14)), "text-transform": "uppercase", "text-letter-spacing": 0.1,
                    "text-max-width": 6},
         "paint": text_paint("#6a567d")},
    ]


def contours():
    def line(lid, layer, minzoom, color, width):
        return {"id": f"contour-{lid}", "type": "line", "source": "contours", "source-layer": layer, "minzoom": minzoom,
                "layout": {"line-join": "round"}, "paint": {"line-color": color, "line-width": width}}
    return [
        line("10", "c10", 14, CONTOUR, interp((14, 0.45), (15, 0.6), (17, 0.8))),
        line("50", "c50", 12, CONTOUR, interp((12, 0.45), (15, 0.8), (17, 1.0))),
        line("100", "c100", 10, CONTOUR_INDEX, interp((10, 0.4), (13, 0.9), (15, 1.2), (17, 1.5))),
    ]


def contour_labels():
    def label(lid, layer, minzoom):
        return {"id": f"contour-label-{lid}", "type": "symbol", "source": "contours", "source-layer": layer,
                "minzoom": minzoom,
                "layout": {"symbol-placement": "line", "text-field": ["to-string", ["get", "ele"]], "text-font": REGULAR,
                           "text-size": interp((12, 8.5), (14, 9.5), (17, 10.5)), "symbol-spacing": 420, "text-max-angle": 25,
                           "text-padding": 4, "symbol-sort-key": 90000},
                "paint": text_paint(CONTOUR_TEXT, halo="rgba(247,244,236,0.9)", width=1.5)}
    return [label("100", "c100", 12), label("50", "c50", 14)]


def clamp(layers, minzoom=None, maxzoom=None, suffix=""):
    out = []
    for layer in layers:
        layer = json.loads(json.dumps(layer))
        lo = max(layer.get("minzoom", 0), minzoom if minzoom is not None else 0)
        hi = min(layer.get("maxzoom", 24), maxzoom if maxzoom is not None else 24)
        if lo >= hi:
            continue
        if lo > 0:
            layer["minzoom"] = lo
        if hi < 24:
            layer["maxzoom"] = hi
        layer["id"] += suffix
        out.append(layer)
    return out


EARLY_POIS = ("saddle", "hut", "shelter", "spring", "cave", "camp", "viewpoint")
"""POI layers the extras set also holds (from z13): the detail tiles have them in z15 only."""


def retimed_detail_labels(layers: list[dict]) -> list[dict]:
    """Detail labels from z10, except what the extras set draws before the detail tiles hold it."""
    out = []
    for layer in clamp(layers, minzoom=10):
        lid = layer["id"].removeprefix("detail-")
        if lid in ("place-minor", "poi-peak"):
            layer["minzoom"] = max(layer.get("minzoom", 0), 13)
        elif lid.removeprefix("poi-") in EARLY_POIS and lid.startswith("poi-"):
            layer["minzoom"] = max(layer.get("minzoom", 0), 15)
        out.append(layer)
    return out


def extras_labels(layers: list[dict]) -> list[dict]:
    """Peaks and minor places in z12, outdoor points in z13-14: copies of the detail tiles' points."""
    out = []
    for layer in layers:
        lid = layer["id"].removeprefix("extras-")
        if lid in ("place-minor", "poi-peak"):
            out += clamp([layer], minzoom=12, maxzoom=13)
        elif lid.startswith("poi-") and lid.removeprefix("poi-") in EARLY_POIS:
            out += clamp([layer], minzoom=13, maxzoom=15)
    return out


def style(tiles_url: str) -> dict:
    t = tiles_url.rstrip("/")
    lines = lambda s: water_lines(s) + cliffs(s) + buildings(s) + protected_areas(s) + roads(s) + paths(s) + boundaries(s)
    labels = lambda s: water_labels(s) + road_labels(s) + pois(s) + places(s)
    layers = [{"id": "background", "type": "background", "paint": {"background-color": BACKGROUND}}]
    # 1. Base source at every zoom; past z9 it is the fallback outside the canyon zones (hidden inside them).
    layers += clamp(fills("base"))
    layers += clamp(lines("base") + labels("base"), minzoom=10, suffix="-fallback")
    # 2. Detail areas, then relief, then contours.
    layers += clamp(fills("detail"), minzoom=10)
    layers.append({"id": "hillshade", "type": "hillshade", "source": "terrain",
                   "paint": {"hillshade-exaggeration": interp((5, 0.3), (10, 0.38), (14, 0.32), (17, 0.26)),
                             "hillshade-shadow-color": "#4a3e2c", "hillshade-highlight-color": "#ffffff",
                             "hillshade-accent-color": "#5a4f40", "hillshade-illumination-direction": 335}})
    layers += contours()
    # 3. Lines and labels: base up to z10, detail from z10.
    layers += clamp(lines("base"), maxzoom=10)
    layers += clamp(lines("detail"), minzoom=10)
    layers += contour_labels()
    layers += clamp(labels("base"), maxzoom=10)
    layers += retimed_detail_labels(labels("detail"))
    layers += extras_labels(labels("extras"))
    return {
        "version": 8,
        "name": "Descente Canyon topo",
        "glyphs": GLYPHS,
        "sprite": SPRITE,
        "sources": {
            "base": {"type": "vector", "tiles": [f"{t}/base/{{z}}/{{x}}/{{y}}.pbf"], "minzoom": 0, "maxzoom": 9,
                     "attribution": OSM_ATTRIBUTION},
            "detail": {"type": "vector", "tiles": [f"{t}/detail/{{z}}/{{x}}/{{y}}.pbf"], "minzoom": 10, "maxzoom": 15,
                       "attribution": OSM_ATTRIBUTION},
            "terrain": {"type": "raster-dem", "tiles": [f"{t}/terrain/{{z}}/{{x}}/{{y}}.webp"], "tileSize": 512,
                        "encoding": "terrarium", "minzoom": 0, "maxzoom": 12, "attribution": TERRAIN_ATTRIBUTION},
            "contours": {"type": "vector", "tiles": [f"{t}/contours/{{z}}/{{x}}/{{y}}.pbf"], "minzoom": 10, "maxzoom": 14,
                         "attribution": TERRAIN_ATTRIBUTION},
            "extras": {"type": "vector", "tiles": [f"{t}/extras/{{z}}/{{x}}/{{y}}.pbf"], "minzoom": 12, "maxzoom": 14,
                       "attribution": OSM_ATTRIBUTION},
        },
        "layers": layers,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--tiles-url", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    out = Path(args.output)
    if not args.tiles_url.strip():
        # A build without a server ships no topo style: its maps stay on OpenTopoMap.
        out.unlink(missing_ok=True)
        print(f"{out}: no tiles URL, no style")
        raise SystemExit(0)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(style(args.tiles_url), ensure_ascii=False, separators=(",", ":")) + "\n")
    print(f"{out}: {len(style(args.tiles_url)['layers'])} layers")
