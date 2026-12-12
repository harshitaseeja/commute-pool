-- One active booking per rider per trip (framing §7). The Trip aggregate enforces it under the
-- trip's row lock; this partial unique index is the second line of defence, so a bug or a write
-- that bypasses the aggregate fails instead of storing it. Only CONFIRMED rows count: a no-show
-- doesn't stop a rider booking again.
create unique index booking_one_active_per_rider on booking (trip_id, rider_id) where status = 'CONFIRMED';
