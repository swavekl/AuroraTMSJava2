# Exports tournament/event configuration, entries, draws, match cards and scores,
# doubles pairs, teams, check-in statuses, umpire assignments, and table usage.
# User profile extensions (Okta profile ID to USATT membership ID) are exported
# only for profiles appearing in this tournament. Other profile/account data,
# payments, and audit data are intentionally excluded.
# The destination should have compatible schema and matching profiles for names.
#
# Example:
#   .\export-tournament-data.ps1 -Database auroratmsspring
# By default, output is saved under ..\..\tournamentexport\<tournament name>\.
#
# Import into the local database with:
#   .\import-tournament-data.ps1 -Database auroratmslocal `
#     -InputFile C:\temp\tournament-913.sql
# Both scripts prompt for MySQL credentials. The export defaults to the local
# port-forward at 127.0.0.1:3406; the import defaults to local MySQL port 3306.

[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string] $Database,

    [string] $OutputFile,

    [long] $TournamentId = 0,
    [string] $TournamentName,
    [string] $Username,
    [string] $Password,
    [string] $HostName = '127.0.0.1',
    [int] $Port = 3406,
    [string] $DumpExecutable = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe',
    [string] $MysqlExecutable = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
)

$ErrorActionPreference = 'Stop'

function ConvertTo-NativeArgument([string] $Value) {
    $escaped = $Value -replace '(\\*)"', '$1$1\"'
    $escaped = $escaped -replace '(\\+)$', '$1$1'
    return '"' + $escaped + '"'
}

function Resolve-MySqlExecutable([string] $ExecutableName) {
    if (Test-Path -LiteralPath $ExecutableName -PathType Leaf) {
        return (Resolve-Path -LiteralPath $ExecutableName).Path
    }
    $command = Get-Command -Name $ExecutableName -CommandType Application -ErrorAction SilentlyContinue
    if ($command) {
        return $command.Source
    }
    $searchRoots = @()
    if ($env:ProgramFiles) {
        $searchRoots += Join-Path $env:ProgramFiles 'MySQL'
    }
    if (${env:ProgramFiles(x86)}) {
        $searchRoots += Join-Path ${env:ProgramFiles(x86)} 'MySQL'
    }
    $searchRoots = $searchRoots | Where-Object { Test-Path -LiteralPath $_ -PathType Container }
    foreach ($root in $searchRoots) {
        $match = Get-ChildItem -LiteralPath $root -Filter $ExecutableName -File -Recurse -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if ($match) {
            return $match.FullName
        }
    }
    throw "Cannot find $ExecutableName. Add MySQL client tools to PATH or pass its full path using -DumpExecutable or -MysqlExecutable."
}

$usernameWasProvided = $PSBoundParameters.ContainsKey('Username')
$passwordWasProvided = $PSBoundParameters.ContainsKey('Password')
$credential = $null
if (-not $usernameWasProvided -or -not $passwordWasProvided) {
    $promptUsername = if ($usernameWasProvided) { $Username } else { $null }
    $credential = Get-Credential -UserName $promptUsername -Message "Enter MySQL credentials for $Database at ${HostName}:$Port"
    if ($null -eq $credential) {
        throw 'MySQL credentials are required.'
    }
    if (-not $usernameWasProvided) {
        $Username = $credential.UserName
    }
    if (-not $passwordWasProvided) {
        $Password = $credential.GetNetworkCredential().Password
    }
}
if ([string]::IsNullOrWhiteSpace($Username) -or $null -eq $Password) {
    throw 'A MySQL username and password are required.'
}
$mysqlPassword = $Password
if ($mysqlPassword.Contains("`r") -or $mysqlPassword.Contains("`n")) {
    throw 'The MySQL password cannot contain line breaks.'
}
$resolvedDumpExecutable = Resolve-MySqlExecutable $DumpExecutable
$resolvedMysqlExecutable = Resolve-MySqlExecutable $MysqlExecutable

if ($TournamentId -le 0) {
    if ([string]::IsNullOrWhiteSpace($TournamentName)) {
        $TournamentName = Read-Host 'Tournament name to export'
    }
    if ([string]::IsNullOrWhiteSpace($TournamentName)) {
        throw 'A tournament name is required when no tournament ID is supplied.'
    }

    # Compare by a UTF-8 hex literal so apostrophes and other name characters
    # cannot alter the SQL lookup.
    $nameHex = [System.BitConverter]::ToString([System.Text.Encoding]::UTF8.GetBytes($TournamentName)).Replace('-', '')
    $lookupQuery = "SELECT id FROM tournament WHERE name = CONVERT(0x$nameHex USING utf8mb4)"
    $lookupProcess = [System.Diagnostics.Process]::new()
    $lookupProcess.StartInfo = [System.Diagnostics.ProcessStartInfo]::new()
    $lookupProcess.StartInfo.FileName = $resolvedMysqlExecutable
    $lookupProcess.StartInfo.UseShellExecute = $false
    $lookupProcess.StartInfo.RedirectStandardOutput = $true
    $lookupProcess.StartInfo.RedirectStandardError = $true
    $lookupArguments = @(
        "--host=$HostName",
        "--port=$Port",
        "--user=$Username",
        '--default-character-set=utf8mb4',
        '--batch',
        '--skip-column-names',
        "--execute=$lookupQuery",
        $Database
    )
    $lookupProcess.StartInfo.Arguments = ($lookupArguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    $lookupProcess.StartInfo.EnvironmentVariables['MYSQL_PWD'] = $mysqlPassword
    if (-not $lookupProcess.Start()) {
        throw 'Could not start mysql to look up the tournament name.'
    }
    $lookupOutputTask = $lookupProcess.StandardOutput.ReadToEndAsync()
    $lookupErrorTask = $lookupProcess.StandardError.ReadToEndAsync()
    $lookupProcess.WaitForExit()
    $lookupOutput = $lookupOutputTask.GetAwaiter().GetResult().Trim()
    $lookupError = $lookupErrorTask.GetAwaiter().GetResult()
    if ($lookupProcess.ExitCode -ne 0) {
        throw "Could not look up tournament '$TournamentName': $lookupError"
    }
    $lookupProcess.Dispose()

    $matchingTournamentIds = @($lookupOutput -split '\s+' | Where-Object { $_ -match '^\d+$' } | ForEach-Object { [long] $_ })
    if ($matchingTournamentIds.Count -eq 0) {
        throw "No tournament named '$TournamentName' was found in database '$Database'."
    }
    if ($matchingTournamentIds.Count -gt 1) {
        throw "More than one tournament is named '$TournamentName' (IDs: $($matchingTournamentIds -join ', ')). Rerun with -TournamentId to choose the correct one."
    }
    $TournamentId = $matchingTournamentIds[0]
    Write-Host "Matched tournament '$TournamentName' to ID $TournamentId."
}

if ([string]::IsNullOrWhiteSpace($TournamentName)) {
    $TournamentName = Read-Host 'Tournament name for the export folder'
}
if ([string]::IsNullOrWhiteSpace($TournamentName)) {
    throw 'A tournament name is required to create the export folder.'
}

if ([string]::IsNullOrWhiteSpace($OutputFile)) {
    $safeTournamentFolderName = $TournamentName -replace '[<>:"/\\|?*\x00-\x1F]', '_'
    $safeTournamentFolderName = $safeTournamentFolderName.Trim().TrimEnd('.')
    if ([string]::IsNullOrWhiteSpace($safeTournamentFolderName)) {
        throw 'The tournament name cannot be used as an export folder name.'
    }
    $repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
    $outputDirectory = Join-Path $repositoryRoot (Join-Path 'tournamentexport' $safeTournamentFolderName)
    $OutputFile = Join-Path $outputDirectory "tournament-$TournamentId.sql"
    Write-Host "Export folder: $outputDirectory"
}

$resolvedOutputFile = [System.IO.Path]::GetFullPath($OutputFile)
$outputDirectory = [System.IO.Path]::GetDirectoryName($resolvedOutputFile)
if (-not (Test-Path -LiteralPath $outputDirectory -PathType Container)) {
    New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
}

$utf8WithoutBom = [System.Text.UTF8Encoding]::new($false)
$writer = [System.IO.StreamWriter]::new($resolvedOutputFile, $false, $utf8WithoutBom)
try {
    $writer.WriteLine('-- Tournament data export for tournament ID {0}' -f $TournamentId)
    $writer.WriteLine('-- Import into an existing AuroraTMS schema. IDs are preserved.')
    $writer.WriteLine('SET FOREIGN_KEY_CHECKS=0;')
    $writer.WriteLine('START TRANSACTION;')

    $tables = @(
        @{ Name = 'tournament'; Where = "id=$TournamentId" },
        @{ Name = 'tournamentevent'; Where = "tournament_fk=$TournamentId" },
        @{ Name = 'tournamententry'; Where = "tournament_fk=$TournamentId" },
        @{ Name = 'userprofileext'; Where = "profile_id IN (SELECT DISTINCT profile_id FROM tournamententry WHERE tournament_fk=$TournamentId)" },
        @{ Name = 'club'; Where = "id IN (SELECT DISTINCT club_fk FROM userprofileext WHERE club_fk IS NOT NULL AND profile_id IN (SELECT DISTINCT profile_id FROM tournamententry WHERE tournament_fk=$TournamentId))" },
        @{ Name = 'tournamentevententry'; Where = "tournament_fk=$TournamentId" },
        @{ Name = 'team'; Where = "tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk=$TournamentId)" },
        @{ Name = 'team_member'; Where = "tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk=$TournamentId)" },
        @{ Name = 'doublespair'; Where = "tournament_event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk=$TournamentId)" },
        @{ Name = 'drawitem'; Where = "event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk=$TournamentId)" },
        @{ Name = 'matchcard'; Where = "event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk=$TournamentId)" },
        @{ Name = 'matches'; Where = "match_card_fk IN (SELECT id FROM matchcard WHERE event_fk IN (SELECT id FROM tournamentevent WHERE tournament_fk=$TournamentId))" },
        @{ Name = 'umpirework'; Where = "tournament_fk=$TournamentId" },
        @{ Name = 'playerstatus'; Where = "tournament_id=$TournamentId" },
        @{ Name = 'table_usage'; Where = "tournament_fk=$TournamentId" }
    )

    foreach ($table in $tables) {
        Write-Host "Exporting $($table.Name)..."
        $process = [System.Diagnostics.Process]::new()
        $process.StartInfo = [System.Diagnostics.ProcessStartInfo]::new()
        $process.StartInfo.FileName = $resolvedDumpExecutable
        $process.StartInfo.UseShellExecute = $false
        $process.StartInfo.RedirectStandardOutput = $true
        $process.StartInfo.RedirectStandardError = $true
        $arguments = @(
            "--host=$HostName",
            "--port=$Port",
            "--user=$Username",
            '--default-character-set=utf8mb4',
            '--single-transaction',
            '--skip-lock-tables',
            '--skip-add-locks',
            '--skip-disable-keys',
            '--no-create-info',
            '--complete-insert',
            '--skip-extended-insert',
            '--skip-triggers',
            '--skip-comments',
            $Database,
            $table.Name,
            "--where=$($table.Where)"
        )
        $process.StartInfo.Arguments = ($arguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
        $process.StartInfo.EnvironmentVariables['MYSQL_PWD'] = $mysqlPassword

        if (-not $process.Start()) {
            throw "Could not start mysqldump for table $($table.Name)."
        }
        $stdoutTask = $process.StandardOutput.ReadToEndAsync()
        $stderrTask = $process.StandardError.ReadToEndAsync()
        $process.WaitForExit()
        $stdout = $stdoutTask.GetAwaiter().GetResult()
        $stderr = $stderrTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) {
            throw "mysqldump failed for table $($table.Name): $stderr"
        }
        if (-not [string]::IsNullOrWhiteSpace($stdout)) {
            $writer.WriteLine($stdout.TrimEnd())
        }
        $process.Dispose()
    }

    $writer.WriteLine('COMMIT;')
    $writer.WriteLine('SET FOREIGN_KEY_CHECKS=1;')
}
finally {
    $writer.Dispose()
    $mysqlPassword = $null
    $Password = $null
    $credential = $null
}

Write-Host "Export written to $resolvedOutputFile"
