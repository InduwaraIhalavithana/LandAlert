#!/bin/bash
# Runs once, when the database is first created. The API uses this account: it may sign in and nothing else.
# Each Flyway migration then grants it exactly the tables it needs.
set -euo pipefail
sqlplus -s / as sysdba <<SQL
WHENEVER SQLERROR EXIT FAILURE
ALTER SESSION SET CONTAINER = FREEPDB1;
CREATE USER warnings_app IDENTIFIED BY "${API_DB_PASSWORD:?API_DB_PASSWORD is missing}" /* allow-secret: read from .env */;
GRANT CREATE SESSION TO warnings_app;
EXIT
SQL
