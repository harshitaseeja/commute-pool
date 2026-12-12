-- Live trips (ADR-0010, ADR-0011): who drives, when they started, boarding PINs, privacy zones.
-- Rewrites the trip table once (the generated column); no statement timeout for that.
set local statement_timeout = 0;

-- Trips published before M2 had no driver: give each its own, so none shares another's zones.
alter table trip add column driver_id uuid;
update trip set driver_id = gen_random_uuid();
alter table trip alter column driver_id set not null;

alter table trip add column started_at timestamptz;
-- When the start reminder went out (framing §8.4), so each driver gets one.
alter table trip add column start_reminded_at timestamptz;

-- ETAs count from the start once there is one (framing §8.1); search filters on this.
alter table trip add column expected_departure timestamptz
    generated always as (coalesce(started_at, departure)) stored;
drop index trip_departure_idx;
create index trip_expected_departure_idx on trip (expected_departure);

-- The reminder job's query: departed, not started, not reminded. Small, since trips leave it fast.
create index trip_awaiting_start_idx on trip (departure) where started_at is null and start_reminded_at is null;

-- PINs for bookings made before M2: random, like new ones (never shown to anyone yet).
alter table booking add column pin text;
update booking set pin = lpad(floor(random() * 10000)::int::text, 4, '0');
alter table booking alter column pin set not null;
alter table booking add constraint booking_pin_check check (pin ~ '^[0-9]{4}$');

alter table booking add column driver_arrived_at timestamptz;

alter table booking drop constraint booking_status_check;
alter table booking add constraint booking_status_check check (status in ('CONFIRMED', 'BOARDED', 'NO_SHOW'));

-- A boarded rider still holds their seats, so still counts as their one active booking.
drop index booking_one_active_per_rider;
create unique index booking_one_active_per_rider on booking (trip_id, rider_id) where status in ('CONFIRMED', 'BOARDED');

-- Each driver's privacy zones, drawn once per place and kept (ADR-0011). The centre is not the
-- place: it is offset at random, so this table never stores where anyone lives.
create table privacy_zone (
    id         bigint generated always as identity primary key,
    driver_id  uuid        not null,
    centre_lat float8      not null check (centre_lat between -90 and 90),
    centre_lon float8      not null check (centre_lon between -180 and 180),
    radius_m   float8      not null check (radius_m between 400 and 700),
    created_at timestamptz not null default now()
);
create index privacy_zone_driver_idx on privacy_zone (driver_id, id);
