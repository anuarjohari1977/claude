"""Uji sambungan ke MySQL dan PostgreSQL menggunakan pembolehubah persekitaran."""
import os

import psycopg
import pymysql

my = pymysql.connect(
    host=os.environ["MYSQL_HOST"], port=int(os.environ.get("MYSQL_PORT", 3306)),
    user=os.environ["MYSQL_USER"], password=os.environ["MYSQL_PASSWORD"],
    database=os.environ["MYSQL_DATABASE"],
)
with my.cursor() as cur:
    cur.execute("SELECT VERSION()")
    print("MySQL OK:", cur.fetchone()[0])
my.close()

with psycopg.connect() as pg:  # guna PGHOST, PGUSER, PGPASSWORD, PGDATABASE
    print("PostgreSQL OK:", pg.execute("SHOW server_version").fetchone()[0])
