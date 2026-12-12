-- M1: find trips by where their route passes, inside the database (ADR-0007, experiment 003).

-- Every pooled connection caps statements at 5 s (application.yaml), and that includes Flyway's.
-- Adding stored generated columns rewrites every trip row, which takes longer than that on Tier B
-- data. SET LOCAL lasts only until this migration's transaction ends, so the connection goes back
-- to the pool with its 5 s cap. (The rewrite also locks the table for its duration: fine for us;
-- a live system would add a nullable column, backfill in batches and index CONCURRENTLY.)
set local statement_timeout = 0;

create extension if not exists postgis;

-- How far the stored corridor may stray from the real route. Search widens every radius by this,
-- so simplifying can let extra trips through but never hide one. One definition, used by
-- route_corridor below and by the search query (JdbcTrips).
create function route_corridor_tolerance_m() returns float8
    language sql immutable parallel safe
    return 25;

-- WGS84 (longitude/latitude) geometry into the corridor's coordinates: UTM zone 43N (EPSG:32643,
-- metres), Bengaluru's zone. Projected metres, not geography: the same distance check ran 17x
-- slower on geography (experiment 003). The one place that names the projection; another city
-- would need its own zone (ADR-0007).
create function to_corridor_srid(wgs84 geometry) returns geometry
    language sql immutable strict parallel safe
    return ST_Transform(wgs84, 32643);

-- A rider's point, as search compares it with corridors (JdbcTrips).
create function corridor_point(lon float8, lat float8) returns geometry
    language sql immutable strict parallel safe
    return to_corridor_srid(ST_SetSRID(ST_MakePoint(lon, lat), 4326));

-- The route as a line in corridor coordinates, simplified with Douglas-Peucker to within the
-- tolerance: ~460 points become ~30, ~7 KB becomes ~0.5 KB, so the exact distance check is cheap
-- and the column fits in the row instead of a TOAST table. The line is projected once, not point
-- by point (twice as fast to migrate). preserve_collapsed keeps a very short or looping route
-- from simplifying away to NULL.
create function route_corridor(lon float8[], lat float8[]) returns geometry
    language sql immutable strict parallel safe
begin atomic
    select ST_Simplify(
                   to_corridor_srid(ST_SetSRID(ST_MakeLine(ST_MakePoint(p.x, p.y) order by p.i), 4326)),
                   route_corridor_tolerance_m(), true)
    from unnest(lon, lat) with ordinality as p(x, y, i);
end;

-- All three columns are computed by Postgres from the route arrays, so they can never disagree with
-- them, and existing trips get them too. STORED: computed once on insert, not on every read
-- (Postgres 18 makes generated columns virtual unless told otherwise).
alter table trip
    -- Seconds from departure to the last point in free flow: the time filter no longer unpacks the
    -- whole free-flow array of every trip in the window (experiment 002: 548 ms vs 41 ms).
    add column free_flow_seconds float8 not null
        generated always as (point_free_flow_s[cardinality(point_free_flow_s)]) stored,
    -- Length along the route: search bounds an offer's score with it without loading the route (ADR-0008).
    add column route_meters float8 not null
        generated always as (point_offset_m[cardinality(point_offset_m)]) stored,
    add column corridor geometry(LineString, 32643) not null -- the SRID to_corridor_srid produces
        generated always as (route_corridor(point_lon, point_lat)) stored;

create index trip_corridor_idx on trip using gist (corridor);
