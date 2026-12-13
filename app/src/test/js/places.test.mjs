import { test } from "node:test";
import assert from "node:assert/strict";
import { indexPlaces, matchRanges, normalise, searchPlaces } from "../../main/resources/static/js/places.js";

const PLACES = indexPlaces([
    ["Koramangala", "Area", 12.93574, 77.62408],
    ["Electronics City Phase 1", "Area", 12.84968, 77.66497],
    ["Koramangala 5th Block", "Neighbourhood", 12.93484, 77.61898],
    ["Koramangala 1st Block", "Neighbourhood", 12.92772, 77.63278],
    ["Electronic City", "Metro station", 12.85651, 77.66352],
    ["Nexus Koramangala", "Mall", 12.9346, 77.611]
]);

test("names are matched without case, accents or punctuation", () => {
    assert.equal(normalise("  Koramangala 5th-Block "), "koramangala 5th block");
    assert.equal(normalise("Café Coffee Day"), "cafe coffee day");
});

test("every typed word must start a word of the name", () => {
    assert.deepEqual(searchPlaces(PLACES, "koram 5").map(p => p.name), ["Koramangala 5th Block"]);
    assert.deepEqual(searchPlaces(PLACES, "city phase").map(p => p.name), ["Electronics City Phase 1"]);
    assert.deepEqual(searchPlaces(PLACES, "mangala"), [], "not in the middle of a word");
});

test("names starting with the query come first, then better kinds, then shorter names", () => {
    assert.deepEqual(searchPlaces(PLACES, "kora").map(p => p.name),
        ["Koramangala", "Koramangala 5th Block", "Koramangala 1st Block", "Nexus Koramangala"]);
    assert.deepEqual(searchPlaces(PLACES, "electronic").map(p => p.name), ["Electronics City Phase 1", "Electronic City"]);
});

test("nothing until two characters, and at most the limit", () => {
    assert.deepEqual(searchPlaces(PLACES, "k"), []);
    assert.equal(searchPlaces(PLACES, "ko", 2).length, 2);
});

test("the typed part of each word is marked for bold", () => {
    assert.deepEqual(matchRanges("Koramangala 5th Block", "koram 5"), [[0, 5], [12, 13]]);
    assert.deepEqual(matchRanges("Nexus Koramangala", "kor"), [[6, 9]]);
});
