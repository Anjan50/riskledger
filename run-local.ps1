<#
Runs RiskLedger on this machine without Docker.
Uses the installed PostgreSQL programs to run a separate database in .local\pgdata on port 5433.
An existing PostgreSQL service and its data are not touched.
  .\run-local.ps1         build if needed and start on http://localhost:8080
  .\run-local.ps1 -Stop   stop the project's database
#>
param([switch]$Stop, [switch]$Rebuild)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$pg = Get-ChildItem "$env:ProgramFiles\PostgreSQL\*\bin\pg_ctl.exe" -ErrorAction SilentlyContinue |
    Sort-Object { [int]$_.Directory.Parent.Name } | Select-Object -Last 1
if (-not $pg) { throw 'PostgreSQL is not installed. Install it, or use: docker compose up --build' }
$bin = $pg.DirectoryName
$data = "$PSScriptRoot\.local\pgdata"
if ($Stop) { & "$bin\pg_ctl.exe" -D $data stop -m fast; return }

function New-Secret { $b = New-Object byte[] 30
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
    [Convert]::ToBase64String($b).Replace('+', 'x').Replace('/', 'y') }
if (-not (Test-Path .env)) {
    @("DB_PASSWORD=$(New-Secret)", "JWT_SECRET=$(New-Secret)$(New-Secret)", 'ADMIN_USERNAME=admin',
      "ADMIN_PASSWORD=$(New-Secret)", 'SEC_CONTACT=') | Set-Content .env -Encoding ascii
    Write-Host 'Created .env with random secrets. The admin password is in it.'
}
foreach ($line in Get-Content .env) {
    if ($line -match '^\s*([A-Z_]+)=(.*)$') { Set-Item "env:$($Matches[1])" $Matches[2] }
}

if (-not (Test-Path "$data\PG_VERSION")) {
    New-Item -ItemType Directory -Force .local | Out-Null
    $pw = "$PSScriptRoot\.local\pw.txt"
    [IO.File]::WriteAllText($pw, $env:DB_PASSWORD)
    try { & "$bin\initdb.exe" -D $data -U riskledger -A scram-sha-256 --pwfile=$pw -E UTF8 --locale=C | Out-Null }
    finally { Remove-Item $pw }
    if ($LASTEXITCODE) { throw 'initdb failed' }
}
& "$bin\pg_ctl.exe" -D $data status | Out-Null
if ($LASTEXITCODE) {
    # A hidden console of its own keeps the database alive when this window is closed.
    $start = Start-Process "$bin\pg_ctl.exe" -WindowStyle Hidden -PassThru -ArgumentList `
        "-D `"$data`" -l `"$PSScriptRoot\.local\postgres.log`" -o `"-p 5433 -c listen_addresses=localhost`" -w start"
    $null = $start.Handle # needed to read ExitCode later
    $start.WaitForExit()  # not -Wait, which would also wait for the server itself
    if ($start.ExitCode) { throw 'PostgreSQL did not start; see .local\postgres.log' }
}
$env:PGPASSWORD = $env:DB_PASSWORD
$exists = & "$bin\psql.exe" -h localhost -p 5433 -U riskledger -d postgres -tAc "select 1 from pg_database where datname='riskledger'"
if ($exists -ne '1') { & "$bin\createdb.exe" -h localhost -p 5433 -U riskledger riskledger }

if ($Rebuild -or -not (Test-Path target\riskledger.jar)) { & .\mvnw.cmd -q -DskipTests package; if ($LASTEXITCODE) { throw 'Build failed' } }
$env:SERVER_ADDRESS = '127.0.0.1' # reachable from this computer only
Write-Host 'Starting http://localhost:8080 (Ctrl+C to stop)'
& java -jar target\riskledger.jar
