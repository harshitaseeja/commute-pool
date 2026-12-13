"""python3 -m unittest discover deploy/places"""
import unittest

from places import Place, finish, is_generic, kind_of


class PlacesTest(unittest.TestCase):

    def test_kinds_from_osm_tags(self) -> None:
        self.assertEqual(kind_of({"place": "suburb"}), "Area")
        self.assertEqual(kind_of({"station": "subway", "railway": "station"}), "Metro station")
        self.assertEqual(kind_of({"landuse": "commercial", "name": "Bagmane Tech Park"}), "Tech park")
        self.assertIsNone(kind_of({"landuse": "commercial", "name": "Sri Ganesh Arcade"}))

    def test_generic_names(self) -> None:
        for name in ("5th Block", "Sector 2", "Phase 1", "Stage II", "Block A"):
            self.assertTrue(is_generic(name), name)
        for name in ("Koramangala 5th Block", "Electronics City Phase 1", "HSR Layout"):
            self.assertFalse(is_generic(name), name)

    def test_generic_names_get_their_area_or_go(self) -> None:
        rows = finish([
            Place("Jayanagar", "Area", 12.9299, 77.5826),
            Place("Koramangala", "Area", 12.9357, 77.6241),
            Place("5th Block", "Area", 12.9260, 77.5800),   # in Jayanagar
            Place("5th Block", "Area", 12.9348, 77.6190),   # in Koramangala
            Place("9th Block", "Area", 13.2000, 77.8000),   # nowhere near an area
        ])
        self.assertEqual(sorted(p.name for p in rows),
                         ["5th Block, Jayanagar", "5th Block, Koramangala", "Jayanagar", "Koramangala"])

    def test_parts_of_one_place_merge_and_namesakes_far_apart_are_told_apart(self) -> None:
        rows = finish([
            Place("Jayanagar", "Area", 12.9299, 77.5826),
            Place("Whitefield", "Area", 12.9698, 77.7500),
            Place("Majestic", "Metro station", 12.9757, 77.5729),
            Place("Majestic", "Metro station", 12.9760, 77.5733),    # the same station, 50 m on
            Place("Gandhi Nagar", "Neighbourhood", 12.9300, 77.5830),
            Place("Gandhi Nagar", "Neighbourhood", 12.9700, 77.7490),
        ])
        names = sorted(p.name for p in rows)
        self.assertEqual(names.count("Majestic"), 1)
        self.assertIn("Gandhi Nagar, Jayanagar", names)
        self.assertIn("Gandhi Nagar, Whitefield", names)


if __name__ == "__main__":
    unittest.main()
