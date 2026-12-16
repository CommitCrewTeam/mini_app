import json
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone

import psycopg


def report(**values):
    print(json.dumps({"time": datetime.now(timezone.utc).isoformat(), **values}), flush=True)


def connect(args):
    connection = psycopg.connect(
        args.dsn,
        autocommit=True,
        connect_timeout=5,
        application_name=f"profiling:{args.case}",
    )
    try:
        connection.execute(
            "SELECT set_config('statement_timeout', %s, false)",
            (f"{args.query_timeout_seconds}s",),
        )
    except Exception:
        connection.close()
        raise
    return connection


def run(args, case):
    stop = threading.Event()
    with connect(args) as connection:
        case.setup(connection)

    def worker(deadline):
        completed = failed = 0
        total_seconds = 0.0
        try:
            with connect(args) as connection:
                while not stop.is_set() and time.monotonic() < deadline:
                    started = time.monotonic()
                    try:
                        case.execute(connection, args)
                        completed += 1
                    except psycopg.Error as error:
                        failed += 1
                        # Stop on the first error; do not flood a failing DB with retries.
                        stop.set()
                        report(event="query_error", error_type=type(error).__name__, sqlstate=error.sqlstate)
                    finally:
                        total_seconds += time.monotonic() - started
        except psycopg.Error as error:
            failed += 1
            stop.set()
            report(event="connection_error", error_type=type(error).__name__, sqlstate=error.sqlstate)
        return completed, failed, total_seconds

    for concurrency in args.concurrency:
        started = time.monotonic()
        deadline = started + args.duration_seconds
        report(event="stage_start", case=args.case, concurrency=concurrency)
        with ThreadPoolExecutor(max_workers=concurrency) as pool:
            futures = [pool.submit(worker, deadline) for _ in range(concurrency)]
            try:
                results = [future.result() for future in futures]
            except KeyboardInterrupt:
                stop.set()
                report(event="interrupted", detail="Waiting for active queries or their statement timeout")
                raise
        completed = sum(result[0] for result in results)
        failed = sum(result[1] for result in results)
        elapsed = time.monotonic() - started
        report(
            event="stage_end", concurrency=concurrency, completed=completed, failed=failed,
            elapsed_seconds=round(elapsed, 3), throughput_per_second=round(completed / elapsed, 3),
            mean_attempt_seconds=round(sum(result[2] for result in results) / max(completed + failed, 1), 3),
        )
        if stop.is_set():
            return 1
    return 0
