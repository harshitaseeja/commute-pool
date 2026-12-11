# 001 · Last-seat race: naive booking vs row lock

- **Date:** 2026-12-11
- **Test:** first `LastSeatRaceTest`, now `app/src/test/java/.../SeatRaceTest.java` (Testcontainers,
  `postgres:18-alpine`). It also races overlapping, adjacent and multi-seat stretches, and identical publishes.
- **Machine:** Harshit's laptop, Docker Desktop

## Setup

A trip with **1 seat**. 20 riders, each on its own thread, wait at a starting gate (a
`CountDownLatch`), then all call the `BookSeat` use case for the same stretch at once. Each run
counts the `CONFIRMED` rows in the database and what each rider was told. 10 runs per variant.

## Results

| Variant | Runs that oversold | Bookings stored for 1 seat | Riders told "booked" |
|---|---|---|---|
| **Naive:** read trip + bookings, check, insert, in one transaction, no lock | **10 / 10** | 2, 2, 3, 4, 4, 5, 5, 6, 6, 6 | same as stored |
| **Lock, no transaction:** `SELECT … FOR UPDATE`, but each statement commits alone | **4 / 4** (stopped early) | 8, 2, 7, 4 | same as stored |
| **Lock inside the transaction** (`lockById` in `Transactions.inTransaction`) | **0 / 10** | 1 every run | 1 booked, 19 "no seats left" every run |

In the naive runs the other riders didn't get a clean "no seats" either: once the trip was
oversold, `Trip.restore` refused to load it ("stored bookings exceed the capacity"), so every
later booking attempt failed with an error. The aggregate's re-check on load turned silent data
corruption into a loud failure, which is the point of it, but it can't undo the oversell.

## Why the naive version fails

Under READ COMMITTED, every transaction reads the bookings as committed when *it* reads them. All
20 read "0 bookings", all 20 decide the seat is free, and every insert succeeds because nothing
in the database forbids a second row. How many get in depends only on how many read before the
first commit.

## Why the lock fixes it

`SELECT … FOR UPDATE` on the trip row makes the second transaction wait until the first commits.
The bookings are read *after* the lock (framing §7), so the waiter sees the first rider's booking
and gets `NoSeatsLeftException`. The lock only lasts until the end of the transaction, which is
why the "lock, no transaction" variant fails as badly as having no lock.

## What it cost

The locked runs took about as long as the naive ones (~0.5 s per run of 20 bookings including
setup). Contention is per trip, a handful of riders at most, so riders queue for milliseconds.
`lock_timeout = 2s` bounds the worst case. This is the opposite of project 1's single hot SKU,
where one row lock serialised everything.
