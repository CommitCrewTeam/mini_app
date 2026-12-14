-- Hot-row lock profiling for account_balance (auth_service).
--
-- Run once:
--   psql -U ecommerce_user -d auth_service -f auth_service/mytest/k6/stat.sql
-- Watch it while k6 runs (psql, then press \watch 1):
--   psql -U ecommerce_user -d auth_service -f auth_service/mytest/k6/stat.sql
--   \watch 1
--
-- Expected while the 1s profiler is active with VUS=10:
--   row_lock_holders = 1, waiting = 9 on locktype transactionid / Lock wait.
--
-- Notes:
--   * Row (tuple) locks are not exposed in pg_locks, so waiters are counted with
--     pg_blocking_pids(). The holder itself is visible as a RowExclusiveLock on the
--     account_balance relation, released only at COMMIT.
--   * The monitoring session excludes itself (pid <> pg_backend_pid()).

-- 1) Summary
--    "waiting"  = sessions blocked on a Lock (row lock or the lock queue)
--    "root_blockers" = sessions that block others and are not themselves waiting
--                      (with 10 VUs and a 1s hold the chain is: 1 holder + 9 waiters,
--                       so this is 1 - the session sitting in SELECT pg_sleep)
with act as (
    select pid, state, wait_event_type, query,
           pg_blocking_pids(pid) as blockers
    from pg_stat_activity
    where datname = current_database()
      and backend_type = 'client backend'
      and pid <> pg_backend_pid()
), waiting as (
    select pid from act where wait_event_type = 'Lock'
)
select (select count(distinct b)
        from act cross join lateral unnest(blockers) as b
        where b not in (select pid from waiting))   as root_blockers,
       (select count(*) from waiting)               as waiting,
       (select count(*) from act where state = 'active') as active,
       (select count(*) from act)                   as client_sessions;

-- 2) How many sessions wait per row-lock holder
--    pg_blocking_pids() returns hard blockers AND soft blockers (sessions ahead in the
--    lock queue), so a raw count per blocker over-counts. Filtering out blockers that are
--    themselves waiting leaves the single root holder holding account_balance.
with act as (
    select pid, state, wait_event_type, query, xact_start,
           pg_blocking_pids(pid) as blockers
    from pg_stat_activity
    where datname = current_database()
      and pid <> pg_backend_pid()
), waiting as (
    select pid from act where wait_event_type = 'Lock'
), chains as (
    select b as blocker_pid
    from act cross join lateral unnest(blockers) as b
    where wait_event_type = 'Lock'
)
select a.pid                    as holder_pid,
       a.state                  as holder_state,
       now() - a.xact_start     as tx_age,
       left(a.query, 45)        as holder_query,
       count(*)                 as waiting
from chains c
join act a on a.pid = c.blocker_pid
where c.blocker_pid not in (select pid from waiting)
group by a.pid, a.state, a.xact_start, a.query
order by waiting desc;

-- 3) Waiter detail: who waits, on which blocker, for how long
select w.pid,
       round(extract(epoch from now() - w.query_start)::numeric, 2) as waiting_seconds,
       pg_blocking_pids(w.pid) as blockers,
       w.wait_event_type,
       w.wait_event,
       left(w.query, 45)       as query
from pg_stat_activity w
where w.datname = current_database()
  and w.pid <> pg_backend_pid()
  and w.wait_event_type = 'Lock'
order by waiting_seconds desc;

-- 4) Lock-level view: the waiter waits on locktype = 'transactionid', granted = false;
--    the holder owns the granted transactionid lock plus RowExclusiveLock on the table.
select l.pid,
       a.state,
       a.wait_event_type,
       a.wait_event,
       l.locktype,
       l.mode,
       l.granted,
       l.relation::regclass as relation
from pg_locks l
join pg_stat_activity a on a.pid = l.pid
where a.datname = current_database()
  and (not l.granted
       or (l.granted and l.locktype = 'transactionid')
       or (l.granted and l.relation = 'account_balance'::regclass))
order by l.granted, l.pid;

-- 5) The hot row: version stops moving while the lock is held
select account_id, balance, held_amount, version, updated_at
from account_balance
where account_id = 2;

-- 6) Session breakdown (Spring pool vs DBeaver/psql)
select coalesce(application_name, '(none)') as application_name,
       state,
       count(*) as sessions
from pg_stat_activity
where datname = current_database()
  and backend_type = 'client backend'
group by 1, 2
order by sessions desc;

-- 7) Database limits
select current_setting('max_connections')               as max_connections,
       current_setting('superuser_reserved_connections') as reserved_superuser,
       (select count(*) from pg_stat_activity)        as all_sessions,
       (select count(*) from pg_stat_activity
         where backend_type = 'client backend')       as client_backends;
