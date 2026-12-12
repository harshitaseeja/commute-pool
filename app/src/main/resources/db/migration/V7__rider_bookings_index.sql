-- The demo's per-rider cap counts a rider's active bookings (BookSeat.rejectIfOverLimit): an
-- index on the rider keeps that a lookup, not a scan of every booking (review of M4).
create index booking_rider_active_idx on booking (rider_id) where status in ('CONFIRMED', 'BOARDED');
