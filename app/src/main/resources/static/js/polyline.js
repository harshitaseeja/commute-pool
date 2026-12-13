// Google's encoded polyline format at 5 decimals, as the API sends a ride's road (Polyline.java).

/** The points of an encoded polyline, as [lat, lon] pairs. */
export function decodePolyline(text) {
    const points = [];
    let i = 0, lat = 0, lon = 0;
    const next = () => {
        let shift = 0, result = 0, b;
        do {
            b = text.charCodeAt(i++) - 63;
            result |= (b & 0x1f) << shift;
            shift += 5;
        } while (b >= 0x20 && i < text.length);
        return result & 1 ? ~(result >> 1) : result >> 1;
    };
    while (i < text.length) {
        lat += next();
        lon += next();
        points.push([lat / 1e5, lon / 1e5]);
    }
    return points;
}
