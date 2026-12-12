\pset pager off
set statement_timeout = '180s';
alter table exp_trip add column if not exists route_simple geometry(LineString, 32643);
update exp_trip set route_simple = ST_Simplify(route_utm, 25) where route_simple is null;
create index if not exists exp_trip_simple_gist on exp_trip using gist (route_simple);
vacuum analyze exp_trip;
select round(avg(ST_NPoints(route_utm))) pts, round(avg(ST_NPoints(route_simple))) simple_pts,
       round(avg(pg_column_size(route_utm))) bytes, round(avg(pg_column_size(route_simple))) simple_bytes from exp_trip;
create or replace temp view w as
select n, ST_Transform(ST_SetSRID(ST_MakePoint(lon, lat), 4326), 32643) as pt,
       ST_Transform(ST_SetSRID(ST_MakePoint(tlon, tlat), 4326), 32643) as dest,
       ST_Distance(ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography, ST_SetSRID(ST_MakePoint(tlon, tlat), 4326)::geography, false) as d,
       leave - interval '15 min' as earliest, leave + interval '1250 s' + interval '30 min' as latest
from exp_q where n < 50;
\echo == utm_start_and_dest
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select id from exp_trip t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest and ST_DWithin(t.route_utm, w.pt, 1010) and ST_DWithin(t.route_utm, w.dest, 0.5 * w.d * 1.01 + 10)) c;
\echo == simple_start_and_dest
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select id from exp_trip t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest and ST_DWithin(t.route_simple, w.pt, 1010 + 25) and ST_DWithin(t.route_simple, w.dest, 0.5 * w.d * 1.01 + 10 + 25)) c;
\echo == simple_start_only
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select id from exp_trip t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest and ST_DWithin(t.route_simple, w.pt, 1010 + 25)) c;
