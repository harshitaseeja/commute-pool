-- Wrong PINs entered per booking: boarding by PIN locks after 5 (ADR-0010, review of M2).
alter table booking add column pin_failures smallint not null default 0 check (pin_failures >= 0);
