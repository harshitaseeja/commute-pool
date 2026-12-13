// Place suggestions for the From and To boxes, from data/places.json ([name, kind, lat, lon]
// rows, best kinds first). Searched in the browser: free geocoders don't allow search-as-you-type
// (ADR-0014).

/** Lower case, no accents, punctuation as spaces: "Koramangala 5th-Block" → "koramangala 5th block". */
export function normalise(text) {
    return text.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase()
        .replace(/[^a-z0-9]+/g, " ").trim();
}

/** Rows to places, each with its normalised name and words kept for matching. */
export function indexPlaces(rows) {
    return rows.map(([name, kind, lat, lon], rank) => {
        const key = normalise(name);
        return { name, kind, lat, lon, rank, key, words: key.split(" ") };
    });
}

/**
 * The best {@code limit} places for what the rider typed: every typed word must start a word of
 * the name. Names that start with the query come first, then the file's order (better kinds
 * first), then shorter names. Nothing until two characters are typed.
 */
export function searchPlaces(places, query, limit = 6) {
    const q = normalise(query);
    if (q.length < 2) {
        return [];
    }
    const typed = q.split(" ");
    const matches = [];
    for (const place of places) {
        if (typed.every(t => place.words.some(w => w.startsWith(t)))) {
            matches.push({ place, starts: place.key.startsWith(q) ? 0 : 1 });
        }
    }
    matches.sort((a, b) => a.starts - b.starts || a.place.rank - b.place.rank
        || a.place.name.length - b.place.name.length);
    return matches.slice(0, limit).map(m => m.place);
}

/** Where the typed words begin in a name, for bold highlighting: [[start, end], ...]. */
export function matchRanges(name, query) {
    const typed = normalise(query).split(" ").filter(Boolean);
    const ranges = [];
    const re = /[A-Za-z0-9À-ɏ]+/g;
    let m;
    while ((m = re.exec(name)) !== null) {
        const word = normalise(m[0]);
        const t = typed.find(x => word.startsWith(x));
        if (t) {
            ranges.push([m.index, m.index + t.length]);
        }
    }
    return ranges;
}

export async function loadPlaces(url) {
    const response = await fetch(url);
    if (!response.ok) {
        throw new Error(`places: HTTP ${response.status}`);
    }
    return indexPlaces(await response.json());
}
