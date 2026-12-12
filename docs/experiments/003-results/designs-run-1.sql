\pset pager off
set statement_timeout = '180s';
create or replace temp view w as
select n, ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography as pt,
       ST_Transform(ST_SetSRID(ST_MakePoint(lon, lat), 4326), 32643) as pt_utm,
       leave - interval '15 min' as earliest, leave + interval '1250 s' + interval '30 min' as latest
from exp_q where n < 50;

\echo == time_only
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select id from exp_trip t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest) c;
\echo == whole_geog
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select id from exp_trip t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest and ST_DWithin(t.route, w.pt, 1010)) c;
\echo == whole_utm
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select id from exp_trip t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest and ST_DWithin(t.route_utm, w.pt_utm, 1010)) c;
\echo == seg_geog
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select distinct trip_id from exp_seg t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest and ST_DWithin(t.seg, w.pt, 1010)) c;
\echo == seg_utm
explain (analyze, costs off, summary on) select count(*) from w cross join lateral (select distinct trip_id from exp_seg t where t.departure between w.earliest - interval '5 h' and w.latest and t.departure + make_interval(secs => t.dur_s * 2.5) >= w.earliest and ST_DWithin(t.seg_utm, w.pt_utm, 1010)) c;
