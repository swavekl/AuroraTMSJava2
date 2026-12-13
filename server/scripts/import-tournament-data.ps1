[CmdletBinding()]
# Each invocation writes a fresh import-ready SQL copy. MappingFile is the
# persistent source-to-local ID map: it is reused on reruns and updated only
# after a successful full import.
# Use the same -MappingFile path for every import of a tournament.
# Use -GenerateOnly to create and inspect those files without importing them.
param(
    [Parameter(Mandatory = $true)]
    [string] $Database,

    [Parameter(Mandatory = $true)]
    [string] $InputFile,

    [string] $Username,
    [string] $Password,
    [string] $RewrittenFile,
    [string] $MappingFile,
    [switch] $GenerateOnly,
    [switch] $ProfilesAndClubsOnly,
    [string] $HostName = '127.0.0.1',
    [int] $Port = 3306,
    [string] $MysqlExecutable = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe',
    [string] $PythonExecutable = 'python'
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
    throw "Cannot find $ExecutableName. Add MySQL client tools to PATH or pass its full path using -MysqlExecutable."
}

function Decode-HexUtf8([string] $Hex) {
    if ([string]::IsNullOrEmpty($Hex)) { return '' }
    $bytes = New-Object byte[] ($Hex.Length / 2)
    for ($i = 0; $i -lt $bytes.Length; $i++) {
        $bytes[$i] = [Convert]::ToByte($Hex.Substring($i * 2, 2), 16)
    }
    return [System.Text.Encoding]::UTF8.GetString($bytes)
}

function Invoke-MySqlQuery([string] $Query) {
    $queryProcess = [System.Diagnostics.Process]::new()
    $queryProcess.StartInfo = [System.Diagnostics.ProcessStartInfo]::new()
    $queryProcess.StartInfo.FileName = $resolvedMysqlExecutable
    $queryProcess.StartInfo.UseShellExecute = $false
    $queryProcess.StartInfo.RedirectStandardOutput = $true
    $queryProcess.StartInfo.RedirectStandardError = $true
    $queryProcess.StartInfo.StandardOutputEncoding = [System.Text.UTF8Encoding]::new($false)
    $queryArguments = @(
        "--host=$HostName",
        "--port=$Port",
        "--user=$Username",
        '--default-character-set=utf8mb4',
        '--batch',
        '--raw',
        '--skip-column-names',
        "--execute=$Query",
        $Database
    )
    $queryProcess.StartInfo.Arguments = ($queryArguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    $queryProcess.StartInfo.EnvironmentVariables['MYSQL_PWD'] = $mysqlPassword
    try {
        if (-not $queryProcess.Start()) {
            throw 'The process reported that it did not start.'
        }
    } catch {
        throw "Could not start the MySQL client '$resolvedMysqlExecutable' for the local ID lookup: $_"
    }
    $outputTask = $queryProcess.StandardOutput.ReadToEndAsync()
    $errorTask = $queryProcess.StandardError.ReadToEndAsync()
    $queryProcess.WaitForExit()
    $output = $outputTask.GetAwaiter().GetResult()
    $errorText = $errorTask.GetAwaiter().GetResult()
    if ($queryProcess.ExitCode -ne 0) {
        throw "Could not read local ID information: $errorText"
    }
    $queryProcess.Dispose()
    return $output
}

if ($HostName -notin @('localhost', '127.0.0.1', '::1')) {
    throw 'Imports are restricted to a local MySQL host (localhost, 127.0.0.1, or ::1).'
}
if (-not (Test-Path -LiteralPath $InputFile -PathType Leaf)) {
    throw "SQL export file does not exist: $InputFile"
}
$resolvedMysqlExecutable = Resolve-MySqlExecutable $MysqlExecutable

$usernameWasProvided = $PSBoundParameters.ContainsKey('Username')
$passwordWasProvided = $PSBoundParameters.ContainsKey('Password')
$credential = $null
if (-not $usernameWasProvided -or -not $passwordWasProvided) {
    $promptUsername = if ($usernameWasProvided) { $Username } else { $null }
    $credential = Get-Credential -UserName $promptUsername -Message "Enter MySQL credentials for local database $Database at ${HostName}:$Port"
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

$resolvedInputFile = (Resolve-Path -LiteralPath $InputFile).Path
if ([System.IO.Path]::GetFileName($resolvedInputFile) -match '\.import-ready-') {
    throw 'Pass the original export SQL file as -InputFile, not a previously rewritten copy.'
}

$pythonCommand = Get-Command -Name $PythonExecutable -CommandType Application -ErrorAction SilentlyContinue |
    Where-Object { $_.Source -and (Test-Path -LiteralPath $_.Source -PathType Leaf) -and $_.Source -notlike '*\WindowsApps\*' } |
    Select-Object -First 1
if (-not $pythonCommand) {
    throw "Cannot find Python executable '$PythonExecutable'. Install Python 3 or pass -PythonExecutable with its full path."
}
$rewriteScript = Join-Path $PSScriptRoot 'rewrite-tournament-export.py'
$sourceFolder = [System.IO.Path]::GetDirectoryName($resolvedInputFile)
$sourceBaseName = [System.IO.Path]::GetFileNameWithoutExtension($resolvedInputFile)
$attemptStamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
if ([string]::IsNullOrWhiteSpace($RewrittenFile)) {
    $RewrittenFile = Join-Path $sourceFolder "$sourceBaseName.import-ready-$attemptStamp.sql"
}
$resolvedRewrittenFile = [System.IO.Path]::GetFullPath($RewrittenFile)
if ([string]::IsNullOrWhiteSpace($MappingFile)) {
    $MappingFile = Join-Path $sourceFolder "$sourceBaseName.id-map.json"
}
$resolvedMappingFile = [System.IO.Path]::GetFullPath($MappingFile)
$attemptMappingFile = [System.IO.Path]::ChangeExtension($resolvedRewrittenFile, '.id-map.json')
$resolvedAttemptMappingFile = [System.IO.Path]::GetFullPath($attemptMappingFile)
if ([string]::Equals($resolvedAttemptMappingFile, $resolvedMappingFile, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw 'The persistent MappingFile must be different from the per-attempt mapping file.'
}
foreach ($candidate in @($resolvedRewrittenFile, $resolvedAttemptMappingFile)) {
    $candidateDirectory = [System.IO.Path]::GetDirectoryName($candidate)
    if (-not (Test-Path -LiteralPath $candidateDirectory -PathType Container)) {
        New-Item -ItemType Directory -Path $candidateDirectory -Force | Out-Null
    }
    if (Test-Path -LiteralPath $candidate) {
        throw "Refusing to overwrite an earlier import attempt file: $candidate"
    }
}
$persistentMappingDirectory = [System.IO.Path]::GetDirectoryName($resolvedMappingFile)
if (-not (Test-Path -LiteralPath $persistentMappingDirectory -PathType Container)) {
    New-Item -ItemType Directory -Path $persistentMappingDirectory -Force | Out-Null
}

$tablesForMaxId = @('tournament', 'tournamentevent', 'tournamententry', 'tournamentevententry', 'team', 'team_member', 'doublespair', 'drawitem', 'matchcard', 'matches', 'umpirework', 'playerstatus', 'table_usage', 'club')
$metadataQueryParts = @(
    "SELECT CONCAT('T', CHAR(9), id, CHAR(9), HEX(CONVERT(name USING utf8mb4))) FROM tournament",
    "SELECT CONCAT('E', CHAR(9), id, CHAR(9), tournament_fk, CHAR(9), HEX(CONVERT(name USING utf8mb4)), CHAR(9), ordinal_number, CHAR(9), day) FROM tournamentevent",
    "SELECT CONCAT('L', CHAR(9), id, CHAR(9), COALESCE(HEX(CONVERT(club_name USING utf8mb4)), ''), CHAR(9), COALESCE(HEX(CONVERT(city USING utf8mb4)), ''), CHAR(9), COALESCE(HEX(CONVERT(state USING utf8mb4)), '')) FROM club",
    "SELECT CONCAT('C', CHAR(9), tournament_fk, CHAR(9), COUNT(*)) FROM tournamententry GROUP BY tournament_fk"
)
foreach ($tableName in $tablesForMaxId) {
    $metadataQueryParts += "SELECT CONCAT('M', CHAR(9), '$tableName', CHAR(9), COALESCE(MAX(id), 0)) FROM $tableName"
}
$metadataText = Invoke-MySqlQuery ($metadataQueryParts -join '; ')
$localTournaments = @()
$localEvents = @()
$localClubs = @()
$tournamentEntryCounts = @{}
$maxIds = @{}
foreach ($metadataLine in ($metadataText -split "\r?\n")) {
    if ([string]::IsNullOrWhiteSpace($metadataLine)) { continue }
    $fields = $metadataLine -split "`t"
    switch ($fields[0]) {
        'T' {
            $localTournaments += [pscustomobject]@{id = [long]$fields[1]; name = (Decode-HexUtf8 $fields[2])}
        }
        'E' {
            $localEvents += [pscustomobject]@{id = [long]$fields[1]; tournament_fk = [long]$fields[2]; name = (Decode-HexUtf8 $fields[3]); ordinal_number = [int]$fields[4]; day = [int]$fields[5]}
        }
        'L' {
            $localClubs += [pscustomobject]@{id = [long]$fields[1]; club_name = (Decode-HexUtf8 $fields[2]); city = (Decode-HexUtf8 $fields[3]); state = (Decode-HexUtf8 $fields[4])}
        }
        'C' {
            $tournamentEntryCounts[$fields[1]] = [long]$fields[2]
        }
        'M' {
            $maxIds[$fields[1]] = [long]$fields[2]
        }
        default { throw "Unexpected local metadata row: $metadataLine" }
    }
}
$metadata = [pscustomobject]@{
    tournaments = @($localTournaments)
    events = @($localEvents)
    clubs = @($localClubs)
    tournament_entry_counts = $tournamentEntryCounts
    max_ids = $maxIds
}
$metadataPath = [System.IO.Path]::Combine([System.IO.Path]::GetTempPath(), "aurora-tournament-id-metadata-$([guid]::NewGuid().ToString('N')).json")
[System.IO.File]::WriteAllText($metadataPath, ($metadata | ConvertTo-Json -Depth 10), [System.Text.UTF8Encoding]::new($false))

try {
    $rewriteProcess = [System.Diagnostics.Process]::new()
    $rewriteProcess.StartInfo = [System.Diagnostics.ProcessStartInfo]::new()
    $rewriteProcess.StartInfo.FileName = $pythonCommand.Source
    $rewriteProcess.StartInfo.UseShellExecute = $false
    $rewriteProcess.StartInfo.RedirectStandardOutput = $true
    $rewriteProcess.StartInfo.RedirectStandardError = $true
    $rewriteProcess.StartInfo.StandardOutputEncoding = [System.Text.UTF8Encoding]::new($false)
    $rewriteArguments = @($rewriteScript, '--input', $resolvedInputFile, '--metadata', $metadataPath,
        '--output', $resolvedRewrittenFile, '--mapping', $resolvedAttemptMappingFile)
    if ((Test-Path -LiteralPath $resolvedMappingFile -PathType Leaf) -and -not $ProfilesAndClubsOnly) {
        $rewriteArguments += @('--previous-mapping', $resolvedMappingFile)
    }
    if ($ProfilesAndClubsOnly) {
        $rewriteArguments += '--profiles-and-clubs-only'
    }
    $rewriteProcess.StartInfo.Arguments = ($rewriteArguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    try {
        if (-not $rewriteProcess.Start()) {
            throw 'The process reported that it did not start.'
        }
    } catch {
        throw "Could not start the Python rewriter '$($pythonCommand.Source)': $_"
    }
    $rewriteOutputTask = $rewriteProcess.StandardOutput.ReadToEndAsync()
    $rewriteErrorTask = $rewriteProcess.StandardError.ReadToEndAsync()
    $rewriteProcess.WaitForExit()
    $rewriteOutput = $rewriteOutputTask.GetAwaiter().GetResult()
    $rewriteError = $rewriteErrorTask.GetAwaiter().GetResult()
    if ($rewriteProcess.ExitCode -ne 0) {
        throw "Could not generate the rewritten import copy: $rewriteError"
    }
    $rewriteProcess.Dispose()
    Write-Host "ID rewrite: $rewriteOutput"
    Write-Host "Rewritten SQL: $resolvedRewrittenFile"
    Write-Host "ID mapping for this attempt: $resolvedAttemptMappingFile"
    Write-Host "Persistent ID map: $resolvedMappingFile"
}
finally {
    Remove-Item -LiteralPath $metadataPath -Force -ErrorAction SilentlyContinue
}

if ($GenerateOnly) {
    $mysqlPassword = $null
    $Password = $null
    $credential = $null
    return
}

$process = [System.Diagnostics.Process]::new()
$process.StartInfo = [System.Diagnostics.ProcessStartInfo]::new()
$process.StartInfo.FileName = $resolvedMysqlExecutable
$process.StartInfo.UseShellExecute = $false
$process.StartInfo.RedirectStandardInput = $true
$process.StartInfo.RedirectStandardOutput = $true
$process.StartInfo.RedirectStandardError = $true
$arguments = @("--host=$HostName", "--port=$Port", "--user=$Username", '--default-character-set=utf8mb4', $Database)
$process.StartInfo.Arguments = ($arguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
$process.StartInfo.EnvironmentVariables['MYSQL_PWD'] = $mysqlPassword
try {
    if (-not $process.Start()) {
        throw 'The process reported that it did not start.'
    }
} catch {
    throw "Could not start the MySQL client '$resolvedMysqlExecutable' for the import: $_"
}

$stdoutTask = $process.StandardOutput.ReadToEndAsync()
$stderrTask = $process.StandardError.ReadToEndAsync()
try {
    $inputStream = [System.IO.File]::OpenRead($resolvedRewrittenFile)
    try {
        $inputStream.CopyTo($process.StandardInput.BaseStream)
    }
    finally {
        $inputStream.Dispose()
        $process.StandardInput.Close()
    }
    $process.WaitForExit()
    $stdout = $stdoutTask.GetAwaiter().GetResult()
    $stderr = $stderrTask.GetAwaiter().GetResult()
    if ($process.ExitCode -ne 0) {
        throw "mysql import failed with exit code $($process.ExitCode): $stderr"
    }
    if (-not [string]::IsNullOrWhiteSpace($stderr)) {
        Write-Warning $stderr.Trim()
    }
}
finally {
    $process.Dispose()
    $mysqlPassword = $null
    $Password = $null
    $credential = $null
}

if ($ProfilesAndClubsOnly) {
    Write-Host "Imported player profile and club data into local database '$Database'. Original export was left unchanged."
} else {
    if (Test-Path -LiteralPath $resolvedMappingFile -PathType Leaf) {
        $mappingBackup = "$resolvedMappingFile.backup-$attemptStamp"
        Copy-Item -LiteralPath $resolvedMappingFile -Destination $mappingBackup
        Write-Host "Previous persistent ID map backed up to $mappingBackup"
    }
    Move-Item -LiteralPath $resolvedAttemptMappingFile -Destination $resolvedMappingFile -Force
    Write-Host "Persistent ID map updated: $resolvedMappingFile"
    Write-Host "Imported rewritten copy into local database '$Database'. Original export was left unchanged."
}
