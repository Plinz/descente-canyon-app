"""The departments of each French canyon: those its catchment reaches, not only the one it is listed under.

A storm on the upper basin comes down the canyon, whatever border it fell behind. The catalog gives the
department of the canyon; ``canyon-departments.json`` adds those holding 5 % of its catchment or more
(about 120 canyons, computed once by ``server/tools/canyon_departments.py``: the server has no geometry
library). A canyon added since keeps the department of the catalog.
"""
from __future__ import annotations

import json
import re
import sqlite3
import unicodedata
from functools import cache
from pathlib import Path

DATA = Path(__file__).with_name("canyon-departments.json")
OFFICIAL_URL = "https://vigilance.meteofrance.fr/fr"

MAINLAND: dict[str, str] = dict(line.split(" ", 1) for line in """\
01 Ain
02 Aisne
03 Allier
04 Alpes-de-Haute-Provence
05 Hautes-Alpes
06 Alpes-Maritimes
07 Ardèche
08 Ardennes
09 Ariège
10 Aube
11 Aude
12 Aveyron
13 Bouches-du-Rhône
14 Calvados
15 Cantal
16 Charente
17 Charente-Maritime
18 Cher
19 Corrèze
21 Côte-d'Or
22 Côtes-d'Armor
23 Creuse
24 Dordogne
25 Doubs
26 Drôme
27 Eure
28 Eure-et-Loir
29 Finistère
2A Corse-du-Sud
2B Haute-Corse
30 Gard
31 Haute-Garonne
32 Gers
33 Gironde
34 Hérault
35 Ille-et-Vilaine
36 Indre
37 Indre-et-Loire
38 Isère
39 Jura
40 Landes
41 Loir-et-Cher
42 Loire
43 Haute-Loire
44 Loire-Atlantique
45 Loiret
46 Lot
47 Lot-et-Garonne
48 Lozère
49 Maine-et-Loire
50 Manche
51 Marne
52 Haute-Marne
53 Mayenne
54 Meurthe-et-Moselle
55 Meuse
56 Morbihan
57 Moselle
58 Nièvre
59 Nord
60 Oise
61 Orne
62 Pas-de-Calais
63 Puy-de-Dôme
64 Pyrénées-Atlantiques
65 Hautes-Pyrénées
66 Pyrénées-Orientales
67 Bas-Rhin
68 Haut-Rhin
69 Rhône
70 Haute-Saône
71 Saône-et-Loire
72 Sarthe
73 Savoie
74 Haute-Savoie
75 Paris
76 Seine-Maritime
77 Seine-et-Marne
78 Yvelines
79 Deux-Sèvres
80 Somme
81 Tarn
82 Tarn-et-Garonne
83 Var
84 Vaucluse
85 Vendée
86 Vienne
87 Haute-Vienne
88 Vosges
89 Yonne
90 Territoire de Belfort
91 Essonne
92 Hauts-de-Seine
93 Seine-Saint-Denis
94 Val-de-Marne
95 Val-d'Oise""".splitlines())

# Their bulletins are PDF files, without a colour a program can read: only the official page is given.
# (Martinique has no page of its own that answers: the map of France, which links to it.)
OVERSEAS: dict[str, tuple[str, str]] = {
    "971": ("Guadeloupe", f"{OFFICIAL_URL}/guadeloupe"),
    "972": ("Martinique", OFFICIAL_URL),
    "974": ("La Réunion", f"{OFFICIAL_URL}/la-reunion"),
    "976": ("Mayotte", f"{OFFICIAL_URL}/mayotte"),
}

_CODES = {name: code for code, name in MAINLAND.items()} | {name: code for code, (name, _) in OVERSEAS.items()}


def page_url(code: str) -> str:
    """The official page of a department."""
    if code in OVERSEAS:
        return OVERSEAS[code][1]
    if code == "90":
        # The only one without a page at its name.
        return OFFICIAL_URL
    plain = unicodedata.normalize("NFD", MAINLAND[code]).encode("ascii", "ignore").decode("ascii").lower()
    return f"{OFFICIAL_URL}/{re.sub(r'[^a-z0-9]+', '-', plain)}"


@cache
def _catchments() -> dict[int, list[str]]:
    return {int(canyon_id): codes for canyon_id, codes in json.loads(DATA.read_text(encoding="utf-8")).items()}


def of_canyons(catalog: Path, catchments: dict[int, list[str]] | None = None) -> dict[int, list[str]]:
    """Canyon id -> codes of its departments, for the French canyons of the [catalog] the server built.
    [catchments] replaces those of the data file."""
    reached = _catchments() if catchments is None else catchments
    connection = sqlite3.connect(f"file:{catalog}?mode=ro", uri=True)
    try:
        rows = connection.execute("SELECT id, departement FROM canyons WHERE pays = 'France' AND departement IS NOT NULL").fetchall()
    finally:
        connection.close()
    found = {}
    for canyon_id, listed in rows:
        # "Alpes-Maritimes , Var" for a canyon on the border; places the vigilance does not cover are left out.
        codes = {_CODES[name] for name in (part.strip() for part in listed.split(",")) if name in _CODES}
        codes.update(reached.get(canyon_id, []))
        if codes:
            found[canyon_id] = sorted(codes)
    return found
