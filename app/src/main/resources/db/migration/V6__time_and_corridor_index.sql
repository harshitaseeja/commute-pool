-- Search's index on route corridors knew nothing of time: with several days of trips stored it
-- returned every nearby trip of every day, and the departure filter threw most away (114 ms
-- for 404 trips with three days stored, experiment 005 §4). One GiST index on (departure,
-- corridor) narrows both at once: 5-20 ms. btree_gist lets a GiST index hold a timestamp.
-- It builds while holding a lock that blocks writes to trip (a few seconds on our 216k rows). A
-- live system would CREATE INDEX CONCURRENTLY, outside a transaction, instead.
set local statement_timeout = 0;

create extension if not exists btree_gist;
create index trip_departure_corridor_idx on trip using gist (expected_departure, corridor);
drop index trip_corridor_idx;
