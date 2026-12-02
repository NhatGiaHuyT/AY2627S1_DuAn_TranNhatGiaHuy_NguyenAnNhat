# Running on data stored in the PostgreSQL (Neon) database

The program never contains credentials. Put the connection string in an environment variable in your own shell
(use the one from the Neon dashboard; if it was ever pasted into a chat or a repository, rotate the password first).

    PowerShell:  $env:HMP_DB_URL = "postgresql://USER:PASSWORD@HOST/DBNAME?sslmode=require"
    bash / zsh:  export HMP_DB_URL='postgresql://USER:PASSWORD@HOST/DBNAME?sslmode=require'

`channel_binding=require` in the Neon string is accepted and ignored (the connection is still TLS + SCRAM).
Connections are read-only and only SELECT/WITH statements are accepted.

## Steps (classpath separator: `:` on Linux/macOS, `;` on Windows - always quote it)
1. Build:            `./build.sh`   (Windows: see README)
2. Driver, once:     `sh scripts/get_driver.sh`   or   `powershell -File scripts/get_driver.ps1`
3. Check connection: `java -cp "out:lib/*" hmpgsa.DbTool test`
4. See the tables:   `java -cp "out:lib/*" hmpgsa.DbTool list`      (tables, columns, types, approx. row counts)
5. Peek at one:      `java -cp "out:lib/*" hmpgsa.DbTool preview --db-table TABLE`
6. Run directly on the database (pick the form that matches the table):

   one row per item (columns: transaction id, item):
       java -cp "out:lib/*" hmpgsa.Runner --db-table TABLE --db-tx-col TXCOL --db-item-col ITEMCOL --name so_db \
            --arm unguided_v2,residual_prior_k5 --seeds 0-9 --evals 1000 --phase2 gated --out results/so_db.jsonl

   one row per transaction (a text[] / int[] / text column of items):
       java -cp "out:lib/*" hmpgsa.Runner --db-table TABLE --db-item-col ITEMSCOL --name so_db ...

   anything else: `--db-query "SELECT txid, item FROM ... "` (first column = transaction id, second = item).

Useful options: `--db-limit N` (first N transactions), `--db-lower` (lower-case text items, as TheMealDB was processed),
`--db-save data/so_db.txt` (writes the data as a normal dataset file, plus `.map.tsv` with item names when items were
text). Run experiments on the saved file for reproducible results (`--data data/so_db.txt`), since the database may change.

Items that are all non-negative integers are used as they are; text items are mapped to integers (sorted order) - the
algorithm only needs integer ids, exactly like the existing files in `data/`.
