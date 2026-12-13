"""Turns OSM features (GeoJSON sequence from `osmium export`) into the map page's place list.

The page suggests these as the rider types a start or destination, so no geocoding service is
called: Nominatim's usage policy forbids autocomplete, and public Photon is for occasional use
(docs/case-studies/rider-ui-prior-art.md, ADR-0014). Output: a JSON array of
[name, kind, lat, lon] rows, best kinds first, small enough to ship with the page.

    python3 places.py features.geojsonseq ../../app/src/main/resources/static/data/places.json
"""
from __future__ import annotations

import json
import math
import re
import sys
from dataclasses import dataclass, replace
from typing import Iterator

# Bengaluru's service area (ServiceArea.BENGALURU): nothing outside it can be searched.
SOUTH, NORTH, WEST, EAST = 12.75, 13.25, 77.35, 77.90

# Office campuses among landuse=commercial: the rest are mostly shop arcades.
CAMPUS = re.compile(r"tech|park|\bit\b|sez|campus|business|infotech|technolog|itpb|epip|manyata|bagmane|embassy|rmz|prestige",
                    re.IGNORECASE)

# "5th Block", "Sector 2", "Phase 1": a name that means nothing without the area around it.
GENERIC_WORDS = {"block", "stage", "phase", "sector"}
FILLER = re.compile(r"^(\d+(st|nd|rd|th)?|[a-z]|[ivx]+)$")

# Same name and kind closer than this: one place (a station's parts). Further: two places.
SAME_PLACE_M = 1000
# A generic name is labelled with the nearest area this close, else dropped.
AREA_REACH_M = 4000

# Kinds in the order the page ranks equal matches.
KINDS = ["Area", "Metro station", "Tech park", "Neighbourhood", "Railway station", "Mall", "Campus", "Office"]


@dataclass(frozen=True)
class Place:
    name: str
    kind: str
    lat: float
    lon: float


def kind_of(tags: dict[str, str]) -> str | None:
    place = tags.get("place")
    if place in ("suburb", "quarter"):
        return "Area"
    if place in ("neighbourhood", "locality"):
        return "Neighbourhood"
    if tags.get("station") == "subway" or tags.get("subway") == "yes":
        return "Metro station"
    if tags.get("railway") == "station":
        return "Railway station"
    if tags.get("shop") == "mall":
        return "Mall"
    if tags.get("amenity") == "university":
        return "Campus"
    if tags.get("landuse") == "commercial" and CAMPUS.search(tags.get("name", "")):
        return "Tech park"
    if "office" in tags:
        return "Office"
    return None


def centre(geometry: dict) -> tuple[float, float]:
    """A point's coordinates, or the mean of a polygon's outer ring: close enough to aim a walk at."""
    if geometry["type"] == "Point":
        lon, lat = geometry["coordinates"]
        return lat, lon
    ring = geometry["coordinates"][0] if geometry["type"] == "Polygon" else geometry["coordinates"][0][0]
    return sum(p[1] for p in ring) / len(ring), sum(p[0] for p in ring) / len(ring)


def is_generic(name: str) -> bool:
    words = name.casefold().split()
    return any(w in GENERIC_WORDS for w in words) and all(w in GENERIC_WORDS or FILLER.match(w) for w in words)


def metres(a: Place, b: Place) -> float:
    """Distance on a flat local projection: plenty for a city."""
    dy = (a.lat - b.lat) * 111_195
    dx = (a.lon - b.lon) * 111_195 * math.cos(math.radians((a.lat + b.lat) / 2))
    return math.hypot(dx, dy)


def nearest_area(place: Place, areas: list[Place], reach: float) -> Place | None:
    best = min(areas, key=lambda a: metres(place, a), default=None)
    return best if best is not None and metres(place, best) <= reach else None


def label(place: Place, areas: list[Place]) -> Place | None:
    """A generic name gets its area ("5th Block, Jayanagar"); without one nearby it's dropped."""
    if not is_generic(place.name):
        return place
    area = nearest_area(place, areas, AREA_REACH_M)
    return replace(place, name=f"{place.name}, {area.name}") if area else None


def merge(found: list[Place], areas: list[Place]) -> list[Place]:
    """
    Parts of one place (same name and kind within SAME_PLACE_M) become one row. Same-named places
    further apart are all kept, each labelled with its nearest area so a rider can tell them apart.
    """
    groups: dict[tuple[str, str], list[Place]] = {}
    for place in found:
        kept = groups.setdefault((place.name.casefold(), place.kind), [])
        if all(metres(place, k) > SAME_PLACE_M for k in kept):
            kept.append(place)
    merged: dict[tuple[str, str], Place] = {}
    for kept in groups.values():
        for place in kept:
            if len(kept) > 1:
                area = nearest_area(place, [a for a in areas if a.name != place.name], AREA_REACH_M)
                place = replace(place, name=f"{place.name}, {area.name}") if area else place
            merged.setdefault((place.name.casefold(), place.kind), place)
    return list(merged.values())


def features(path: str) -> Iterator[dict]:
    with open(path, encoding="utf-8") as lines:
        for line in lines:
            line = line.strip().lstrip("\x1e")
            if line:
                yield json.loads(line)


def places(path: str) -> list[Place]:
    found: list[Place] = []
    for feature in features(path):
        tags = feature["properties"]
        name = (tags.get("name:en") or tags.get("name") or "").strip()
        kind = kind_of(tags)
        if not name or kind is None:
            continue
        lat, lon = centre(feature["geometry"])
        if not (SOUTH <= lat <= NORTH and WEST <= lon <= EAST):
            continue
        found.append(Place(name, kind, round(lat, 5), round(lon, 5)))
    return finish(found)


def finish(found: list[Place]) -> list[Place]:
    """Labels generic names, merges duplicates, and orders the rows best kinds first."""
    areas = [p for p in found if p.kind == "Area" and not is_generic(p.name)]
    labelled = [p for p in (label(p, areas) for p in found) if p is not None]
    return sorted(merge(labelled, areas), key=lambda p: (KINDS.index(p.kind), p.name.casefold()))


def main() -> None:
    source, target = sys.argv[1], sys.argv[2]
    rows = [[p.name, p.kind, p.lat, p.lon] for p in places(source)]
    with open(target, "w", encoding="utf-8") as out:
        json.dump(rows, out, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(rows)} places -> {target}")


if __name__ == "__main__":
    main()
