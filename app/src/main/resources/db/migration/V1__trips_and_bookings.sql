-- A published trip. The densified route is stored as parallel arrays, one element per route point,
-- and restored exactly: bookings refer to point indices (ADR-0002, ADR-0005).
create table trip (
    id                uuid primary key,
    departure         timestamptz not null,
    seat_capacity     smallint    not null check (seat_capacity between 1 and 6),
    point_lat         float8[]    not null,
    point_lon         float8[]    not null,
    point_offset_m    float8[]    not null,
    point_free_flow_s float8[]    not null,
    point_stoppable   boolean[]   not null,
    created_at        timestamptz not null default now(),
    check (cardinality(point_lat) >= 2
        and cardinality(point_lon) = cardinality(point_lat)
        and cardinality(point_offset_m) = cardinality(point_lat)
        and cardinality(point_free_flow_s) = cardinality(point_lat)
        and cardinality(point_stoppable) = cardinality(point_lat)),
    -- Arrays may hold NULL elements unless told otherwise; a route point is never partly unknown.
    check (array_position(point_lat, null) is null
        and array_position(point_lon, null) is null
        and array_position(point_offset_m, null) is null
        and array_position(point_free_flow_s, null) is null
        and array_position(point_stoppable, null) is null)
);

-- The naive search scan (ADR-0003) filters trips by departure time.
create index trip_departure_idx on trip (departure);

-- A rider's seats on the stretch [from_index, to_index) of a trip's route points. Whether to_index
-- is within the route is checked when the trip is loaded (Trip.restore), not here.
create table booking (
    id         uuid primary key,
    trip_id    uuid        not null references trip (id) on delete cascade,
    rider_id   uuid        not null,
    from_index int         not null check (from_index >= 0),
    to_index   int         not null,
    seats      smallint    not null check (seats between 1 and 6),
    status     text        not null check (status in ('CONFIRMED', 'NO_SHOW')),
    created_at timestamptz not null default now(),
    check (to_index > from_index)
);

-- Serves "the bookings of this trip, in the order they were made".
create index booking_trip_idx on booking (trip_id, created_at, id);
