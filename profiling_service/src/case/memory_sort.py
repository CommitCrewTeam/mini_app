"""Sort generated text without writing application tables."""


def setup(connection):
    pass


def execute(connection, args):
    with connection.transaction():
        connection.execute(
            "SELECT set_config('work_mem', %s, true)", (f"{args.work_mem_mb}MB",)
        )
        # Disable parallel workers so concurrency is controlled by the Python runner.
        connection.execute("SET LOCAL max_parallel_workers_per_gather = 0")
        return connection.execute(
            """
            SELECT sum(length(payload))
            FROM (
                SELECT repeat(md5(g::text), 8) AS payload
                FROM generate_series(1, %s) AS g
                ORDER BY payload
            ) AS sorted_rows
            """,
            (args.rows,),
        ).fetchone()[0]
