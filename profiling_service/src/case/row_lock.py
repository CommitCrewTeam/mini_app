"""Hold a real row lock while sleeping, then commit."""


def setup(connection):
    connection.execute("CREATE SCHEMA IF NOT EXISTS profiling")
    connection.execute(
        "CREATE TABLE IF NOT EXISTS profiling.row_lock (id integer PRIMARY KEY, value bigint NOT NULL)"
    )
    connection.execute(
        "INSERT INTO profiling.row_lock VALUES (1, 0) ON CONFLICT (id) DO NOTHING"
    )


def execute(connection, args):
    with connection.transaction():
        connection.execute("UPDATE profiling.row_lock SET value = value + 1 WHERE id = 1")
        connection.execute("SELECT pg_sleep(%s)", (args.hold_seconds,))
