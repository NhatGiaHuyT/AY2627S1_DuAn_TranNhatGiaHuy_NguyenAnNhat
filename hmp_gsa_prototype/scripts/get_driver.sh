#!/bin/sh
# Downloads the PostgreSQL JDBC driver once into lib/ (needed only for database mode).
set -e
cd "$(dirname "$0")/.."
mkdir -p lib
URL=https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar
curl -fL "$URL" -o lib/postgresql.jar
echo "driver saved to lib/postgresql.jar"
