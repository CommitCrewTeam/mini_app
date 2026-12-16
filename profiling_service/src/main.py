import argparse
import os

import psycopg

from .case import CASES
from .runner import report, run


def positive_int(value):
    number = int(value)
    if number < 1:
        raise argparse.ArgumentTypeError("Must be at least 1")
    return number


def parse_args():
    parser = argparse.ArgumentParser(description="Run PostgreSQL profiling cases with one connection per worker.")
    parser.add_argument("case", choices=CASES)
    parser.add_argument("--dsn", default=os.environ.get(
        "PROFILING_DSN", "postgresql://ecommerce_user:ecommerce_password@127.0.0.1:5432/auth_service"
    ))
    parser.add_argument("--concurrency", nargs="+", type=positive_int, default=[1, 2, 4, 8])
    parser.add_argument("--duration-seconds", type=positive_int, default=15,
                        help="Time to start queries per stage; active queries may outlive this window")
    parser.add_argument("--query-timeout-seconds", type=positive_int, default=30)
    parser.add_argument("--rows", type=positive_int, default=500_000)
    parser.add_argument("--work-mem-mb", type=positive_int, default=128)
    parser.add_argument("--hold-seconds", type=positive_int, default=1)
    return parser.parse_args()


def main():
    args = parse_args()
    try:
        return run(args, CASES[args.case])
    except psycopg.Error as error:
        # Do not print the DSN, which can contain credentials.
        report(event="database_error", error_type=type(error).__name__, sqlstate=error.sqlstate)
        return 1
    except KeyboardInterrupt:
        return 130


if __name__ == "__main__":
    raise SystemExit(main())
