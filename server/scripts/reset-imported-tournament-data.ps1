[CmdletBinding()]
param(
    [string] $Username,
    [string] $Database = 'auroratmsspring',
    [long] $TournamentId = 0,
    [string] $TournamentName
)

$ErrorActionPreference = 'Stop'

# This reset is restricted to the local development database host.
$mysqlHost = '127.0.0.1'
$mysqlPort = 3306
$database = $Database
$tournamentId = $TournamentId
$tournamentName = $TournamentName
$mysqlExecutable = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'

if ($database -notmatch '^[A-Za-z0-9_]+$') {
    throw 'Database must contain only letters, digits, and underscores.'
}
if ($tournamentId -le 0 -and [string]::IsNullOrWhiteSpace($tournamentName)) {
    $tournamentName = Read-Host 'Tournament name to reset'
}
if ($tournamentId -le 0 -and [string]::IsNullOrWhiteSpace($tournamentName)) {
    throw 'A tournament ID or name is required.'
}

if (-not (Test-Path -LiteralPath $mysqlExecutable -PathType Leaf)) {
    $mysqlCommand = Get-Command -Name 'mysql.exe' -CommandType Application -ErrorAction SilentlyContinue |
        Where-Object { $_.Source -and (Test-Path -LiteralPath $_.Source -PathType Leaf) -and $_.Source -notlike '*\WindowsApps\*' } |
        Select-Object -First 1
    if (-not $mysqlCommand) {
        throw "Cannot find mysql.exe. Install MySQL client tools or add them to PATH. Expected default: $mysqlExecutable"
    }
    $mysqlExecutable = $mysqlCommand.Source
}

$credential = $null
if ([string]::IsNullOrWhiteSpace($Username)) {
    $credential = Get-Credential -Message "Enter MySQL credentials for local database $database at ${mysqlHost}:$mysqlPort"
    if ($null -eq $credential) {
        throw 'MySQL credentials are required.'
    }
    $Username = $credential.UserName
    $mysqlPassword = $credential.GetNetworkCredential().Password
} else {
    $credential = Get-Credential -UserName $Username -Message "Enter MySQL password for local database $database at ${mysqlHost}:$mysqlPort"
    if ($null -eq $credential) {
        throw 'MySQL credentials are required.'
    }
    $mysqlPassword = $credential.GetNetworkCredential().Password
}

if ([string]::IsNullOrWhiteSpace($Username) -or [string]::IsNullOrWhiteSpace($mysqlPassword)) {
    throw 'A MySQL username and password are required.'
}
if ($mysqlPassword.Contains("`r") -or $mysqlPassword.Contains("`n")) {
    throw 'The MySQL password cannot contain line breaks.'
}

function ConvertTo-NativeArgument([string] $Value) {
    $escaped = $Value -replace '(\\*)"', '$1$1\"'
    $escaped = $escaped -replace '(\\+)$', '$1$1'
    return '"' + $escaped + '"'
}

function Invoke-LocalMySql([string] $Query) {
    $process = [System.Diagnostics.Process]::new()
    $process.StartInfo = [System.Diagnostics.ProcessStartInfo]::new()
    $process.StartInfo.FileName = $mysqlExecutable
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.RedirectStandardOutput = $true
    $process.StartInfo.RedirectStandardError = $true
    $mysqlArguments = @(
        "--host=$mysqlHost",
        "--port=$mysqlPort",
        "--user=$Username",
        '--default-character-set=utf8mb4',
        '--batch',
        '--raw',
        '--skip-column-names',
        "--execute=$Query",
        $database
    )
    $process.StartInfo.Arguments = ($mysqlArguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    $process.StartInfo.EnvironmentVariables['MYSQL_PWD'] = $mysqlPassword

    try {
        if (-not $process.Start()) {
            throw 'The MySQL client did not start.'
        }
    } catch {
        throw "Could not start the MySQL client '$mysqlExecutable': $_"
    }

    $outputTask = $process.StandardOutput.ReadToEndAsync()
    $errorTask = $process.StandardError.ReadToEndAsync()
    $process.WaitForExit()
    $output = $outputTask.GetAwaiter().GetResult().Trim()
    $errorText = $errorTask.GetAwaiter().GetResult()
    $exitCode = $process.ExitCode
    $process.Dispose()
    if ($exitCode -ne 0) {
        throw "MySQL command failed (exit code $exitCode): $errorText"
    }
    return $output
}

try {
    if ($tournamentId -le 0) {
        $nameHex = [System.BitConverter]::ToString([System.Text.Encoding]::UTF8.GetBytes($tournamentName)).Replace('-', '')
        $lookupQuery = "SELECT id FROM tournament WHERE name = CONVERT(0x$nameHex USING utf8mb4)"
        $lookupOutput = Invoke-LocalMySql $lookupQuery
        $matchingIds = @($lookupOutput -split '\s+' | Where-Object { $_ -match '^\d+$' } | ForEach-Object { [long] $_ })
        if ($matchingIds.Count -ne 1) {
            throw "Expected one local tournament named '$tournamentName' in '$database'; found $($matchingIds.Count). No rows were deleted."
        }
        $tournamentId = $matchingIds[0]
    }

    $preflightQuery = "SELECT CONCAT(DATABASE(), CHAR(9), id, CHAR(9), HEX(CONVERT(name USING utf8mb4))) FROM tournament WHERE id=$tournamentId"
    $preflight = Invoke-LocalMySql $preflightQuery
    if ([string]::IsNullOrWhiteSpace($tournamentName)) {
        $nameHex = ($preflight -split "`t")[2]
        $nameBytes = New-Object byte[] ($nameHex.Length / 2)
        for ($i = 0; $i -lt $nameBytes.Length; $i++) {
            $nameBytes[$i] = [Convert]::ToByte($nameHex.Substring($i * 2, 2), 16)
        }
        $tournamentName = [System.Text.Encoding]::UTF8.GetString($nameBytes)
    }
    $expectedNameHex = [System.BitConverter]::ToString([System.Text.Encoding]::UTF8.GetBytes($tournamentName)).Replace('-', '')
    $expected = "$database`t$tournamentId`t$expectedNameHex"
    if ($preflight -cne $expected) {
        throw "Safety check failed. Expected exactly '$expected'; MySQL returned '$preflight'. No rows were deleted."
    }

    Write-Host "Target verified: $database on ${mysqlHost}:$mysqlPort, tournament $tournamentId ($tournamentName)."
    Write-Host 'This removes imported entries, results, draws, teams, status, and table-use rows.'
    Write-Host 'Tournament/event configuration, clubs, and userprofileext are preserved.'
    $confirmation = Read-Host "Type RESET $tournamentName to continue"
    if ($confirmation -cne "RESET $tournamentName") {
        Write-Host 'Reset cancelled. No rows were deleted.'
        return
    }

    $resetSql = @"
SET FOREIGN_KEY_CHECKS = 0;
START TRANSACTION;

DELETE FROM table_usage WHERE tournament_fk = $tournamentId;
DELETE FROM umpirework WHERE tournament_fk = $tournamentId;
DELETE FROM matches
WHERE match_card_fk IN (
    SELECT id FROM matchcard WHERE event_fk IN (
        SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId
    )
);
DELETE FROM drawitem
WHERE event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId);
DELETE FROM doublespair
WHERE tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId);
DELETE FROM team_member
WHERE tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId);
DELETE FROM cart_session
WHERE payment_refund_for = 0
  AND object_id IN (SELECT id FROM tournamententry WHERE tournament_fk = $tournamentId);
SELECT CONCAT('cart_session rows removed', CHAR(9), ROW_COUNT());
DELETE FROM tournamentevententry WHERE tournament_fk = $tournamentId;
DELETE FROM team
WHERE tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId);
DELETE FROM matchcard
WHERE event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId);
DELETE FROM playerstatus WHERE tournament_id = $tournamentId;
DELETE FROM tournamententry WHERE tournament_fk = $tournamentId;

SET FOREIGN_KEY_CHECKS = 1;
COMMIT;

SELECT 'tournamententry' AS table_name, COUNT(*) AS remaining_rows
FROM tournamententry WHERE tournament_fk = $tournamentId
UNION ALL
SELECT 'tournamentevententry', COUNT(*)
FROM tournamentevententry WHERE tournament_fk = $tournamentId
UNION ALL
SELECT 'team', COUNT(*) FROM team
WHERE tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId)
UNION ALL
SELECT 'team_member', COUNT(*) FROM team_member
WHERE tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId)
UNION ALL
SELECT 'doublespair', COUNT(*) FROM doublespair
WHERE tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId)
UNION ALL
SELECT 'drawitem', COUNT(*) FROM drawitem
WHERE event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId)
UNION ALL
SELECT 'matchcard', COUNT(*) FROM matchcard
WHERE event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId)
UNION ALL
SELECT 'matches', COUNT(*) FROM matches
WHERE match_card_fk IN (SELECT id FROM matchcard WHERE event_fk IN (
    SELECT id FROM tournamentevent WHERE tournament_fk = $tournamentId
))
UNION ALL
SELECT 'umpirework', COUNT(*) FROM umpirework WHERE tournament_fk = $tournamentId
UNION ALL
SELECT 'playerstatus', COUNT(*) FROM playerstatus WHERE tournament_id = $tournamentId
UNION ALL
SELECT 'table_usage', COUNT(*) FROM table_usage WHERE tournament_fk = $tournamentId;
"@

    $result = Invoke-LocalMySql $resetSql
    Write-Host 'Reset completed. Remaining row counts:'
    Write-Host $result
} finally {
    $mysqlPassword = $null
    $credential = $null
}
