"""Writes ``build/debit-model/pieq/server.json``: the rating curves the server applies to the real-time
levels of ARPA Piemonte (``dcserver/predictions/river_networks/arpap.py``), copied into the asset by
``export_river_gauges.py``.

Only the gauges ``fetch_pieq.py`` found usable (``realtime`` in ``sites.json``) and whose latest curve
still gives back the validated discharges (``fetch_pieq.holds``).

    PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/export_pieq_curves.py
"""
from __future__ import annotations

import argparse
import json
import time
from pathlib import Path

from fetch_pieq import holds, rating_curves


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dir", default="build/debit-model/pieq")
    parser.add_argument("--delay-s", type=float, default=0.5)
    args = parser.parse_args()
    out = Path(args.dir)
    curves = rating_curves()
    server, rejected = {}, []
    for site in json.loads((out / "sites.json").read_text()):
        code = site["code"]
        if not site.get("realtime") or code not in curves:
            continue
        if not holds(code, curves[code]):
            rejected.append(site["label"])
            continue
        level, flow, start = curves[code]
        server[code] = {"curve": [[float(h), float(q)] for h, q in zip(level, flow)], "curveStart": start[:10]}
        time.sleep(args.delay_s)
    (out / "server.json").write_text(json.dumps(server, separators=(",", ":")))
    print(f"{len(server)} rating curves, {len(rejected)} rejected: {', '.join(rejected)}")


if __name__ == "__main__":
    main()
