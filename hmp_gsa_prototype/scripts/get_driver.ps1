# Downloads the PostgreSQL JDBC driver once into lib\ (needed only for database mode).
Set-Location (Join-Path $PSScriptRoot "..")
New-Item -ItemType Directory -Force lib | Out-Null
Invoke-WebRequest "https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar" -OutFile "lib\postgresql.jar"
Write-Host "driver saved to lib\postgresql.jar"
