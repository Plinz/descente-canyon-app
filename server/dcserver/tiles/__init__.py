"""Base map tiles of the app, served by the API under /tiles/<set>/{z}/{x}/{y}.<ext>.

Five tile sets, each one MBTiles file in <data>/tiles/ (built by `dcserver job tiles`):

    base      Protomaps basemap (OpenStreetMap, schema v4), whole planet, z0-9
    detail    the same, z10-15, only around the canyons (zones of ZONE_RADIUS_KM around every GPS point)
    terrain   Mapterhorn elevation (terrarium WebP, 512 px), planet z0-6, Europe z7-9, zones z10-12
    contours  contour lines computed here from the terrain (10 m, index lines every 50 and 100 m), zones z10-14
    extras    points of the detail tiles copied one or two zooms earlier (peaks and hamlets in z12,
              huts, springs, passes, caves in z13-14), so the map names them at the scale a topo map does

The app draws them with its own style (scripts/map/build_topo_style.py) and downloads the tiles of a
canyon or an outing for offline use. Outside the zones the base tiles, overzoomed, still show land,
water, main roads and places.
"""
