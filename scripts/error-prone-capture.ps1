#Requires -Version 5.1
<#
.SYNOPSIS
Captures Error Prone (javac) diagnostics from a Maven build and writes them as
per-module `error-prone.xml` reports into each module's target directory, so the
maven-site-collector-plugin can aggregate them into the findings dashboard.

.DESCRIPTION
Error Prone is a javac plugin and does not write a report file of its own; its
diagnostics only go to the compiler output. This script is the Windows port of
`error-prone-capture.sh` and closes that gap:

  1. runs a Maven build (default goal: `compile`) and captures the combined log,
  2. extracts Error Prone / javac diagnostics from the log,
  3. groups them per reactor module (longest matching module directory prefix),
  4. writes <module>\target\error-prone.xml for every module with findings.

Usage (run from the root of the - multi-module - reactor):

  .\scripts\error-prone-capture.ps1                    # runs `mvn compile`
  .\scripts\error-prone-capture.ps1 test-compile       # any Maven goals/args
  .\scripts\error-prone-capture.ps1 -Log build.log     # convert an existing build log

Maven arguments that start with a dash need PowerShell's end-of-parameters
token, e.g.:

  .\scripts\error-prone-capture.ps1 --% compile -DskipTests

Afterwards run the collector (the default file name already matches):

  mvn io.github.ralfbattenfeld:maven-site-collector-plugin:<version>:collect

Recognized line formats (Maven prints each compilation error twice - in the
compilation section and in the failure summary - duplicates are removed):

  [ERROR] C:\abs\path\Foo.java:[9,19] [MissingOverride] message   (Maven compiler plugin)
  C:\abs\path\Foo.java:9: error: [MissingOverride] message         (plain javac)

Notes:
  * The captured build log is kept at <reactor-root>\target\error-prone-build.log.
  * Stale `error-prone.xml` reports from previous capture runs are removed, so
    findings that are gone disappear from the dashboard.
  * The build's exit status is printed but does not abort the capture - failing
    builds are exactly where Error Prone ERROR diagnostics are most important.
#>

[CmdletBinding()]
param(
    # Convert an existing build log instead of running Maven.
    [Parameter(Mandatory = $false)]
    [string]$Log,

    # Maven goals/arguments passed through to `mvn` (default: `compile`).
    [Parameter(Position = 0, ValueFromRemainingArguments = $true)]
    [string[]]$MavenArgs
)

$ErrorActionPreference = 'Stop'

$ReportName = 'error-prone.xml'
$Root = (Get-Location).Path

if (-not $MavenArgs -or $MavenArgs.Count -eq 0) {
    $MavenArgs = @('compile')
}

$workLog = Join-Path ([System.IO.Path]::GetTempPath()) ("error-prone-capture-" + [Guid]::NewGuid() + ".log")

$buildStatus = 0
if (-not $Log) {
    $mvn = Get-Command mvn -ErrorAction SilentlyContinue
    if (-not $mvn) {
        Write-Error 'Maven (mvn) was not found on PATH.'
        exit 2
    }
    # Run through cmd.exe so that stderr is merged into the captured log the
    # same way `2>&1` does in the bash variant, without PowerShell wrapping
    # stderr lines in error records.
    $argLine = ($MavenArgs | ForEach-Object {
            if ($_ -match '\s') { '"' + $_ + '"' } else { $_ }
        }) -join ' '
    Write-Host (">>> running: mvn $argLine (log kept at target/error-prone-build.log)")
    cmd.exe /c "`"$($mvn.Source)`" $argLine > `"$workLog`" 2>&1"
    $buildStatus = $LASTEXITCODE
    Get-Content $workLog | Write-Host
    $targetRoot = Join-Path $Root 'target'
    if (-not (Test-Path $targetRoot)) {
        New-Item -ItemType Directory -Path $targetRoot -Force | Out-Null
    }
    Copy-Item $workLog (Join-Path $targetRoot 'error-prone-build.log') -Force
} else {
    if (-not (Test-Path $Log)) {
        Write-Error "log file not found: $Log"
        exit 2
    }
    Write-Host ">>> converting existing build log: $Log"
}

# Reactor modules = directories containing a pom.xml (excluding build output).
$moduleDirs = @(
    Get-ChildItem -Path $Root -Recurse -Filter pom.xml -File |
        Where-Object { $_.FullName -notmatch '[\\/](target|\.git|node_modules)[\\/]' } |
        ForEach-Object { $_.Directory.FullName }
)

# Remove stale reports from previous capture runs so removed findings disappear.
foreach ($mod in $moduleDirs) {
    $stale = Join-Path $mod "target\$ReportName"
    if (Test-Path $stale) {
        Remove-Item $stale -Force
    }
}

$ansiRe = [char]27 + '\[[0-9;]*[A-Za-z]'
$levelRe = '^\[(ERROR|WARNING|INFO)\][ \t]*'
$mavenRe = '^(.*?):\[(\d+)(?:,(\d+))?\][ \t]*(?:\[([^\]]+)\][ \t]*)?(.*)$'
$javadocRe = '^(.*?):(\d+):[ \t]*(?:(error|warning|MUST_FIX|SUGGESTION|NOTE)[ \t]*:[ \t]*)?(?:\[([^\]]+)\][ \t]*)?(.*)$'

function ConvertTo-EscapedXmlAttribute([string]$s) {
    if ($null -eq $s) { return '' }
    return $s.Replace('&', '&amp;').Replace('<', '&lt;').Replace('>', '&gt;').Replace('"', '&quot;')
}

$byModule = @{}
$seen = @{}
$total = 0
$unmatched = 0

Get-Content $Log | ForEach-Object {
    $line = $_ -replace $ansiRe, ''
    $line = $line.Trim()
    if (-not $line) { return }

    $sev = ''
    if ($line -match $levelRe) {
        $lvl = $Matches[1]
        $line = $line.Substring($Matches[0].Length).Trim()
        $sev = if ($lvl -eq 'ERROR') { 'error' } elseif ($lvl -eq 'WARNING') { 'warning' } else { 'note' }
    }

    $file = ''; $ln = 0; $col = 0; $check = ''; $msg = ''; $rest = ''
    if ($line -match $mavenRe) {
        # Maven compiler plugin format: path:[line,col] [Check] message
        $file = $Matches[1]
        $ln = [int]$Matches[2]
        $col = if ($Matches[3]) { [int]$Matches[3] } else { 0 }
        $check = $Matches[4]
        $msg = $Matches[5]
    } elseif ($line -match $javadocRe) {
        # Plain javac format: path:line: [severity:] [Check] message
        $file = $Matches[1]
        $ln = [int]$Matches[2]
        $rest = $Matches[5]
        if ($Matches[3]) { $sev = $Matches[3].ToLowerInvariant() }
        $check = $Matches[4]
        $msg = $rest
    } else {
        return
    }

    if (-not $sev) { $sev = 'warning' }

    # Attribute the diagnostic to the module with the longest matching prefix
    # (Windows paths are case-insensitive).
    $fileNorm = $file -replace '\\', '/'
    $best = $null; $bestLen = 0
    foreach ($mod in $moduleDirs) {
        $prefix = ($mod -replace '\\', '/') + '/'
        if ($fileNorm.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase) -and
            $prefix.Length -gt $bestLen) {
            $best = $mod; $bestLen = $prefix.Length
        }
    }
    if (-not $best) {
        $unmatched++
        return
    }
    $rel = $fileNorm.Substring($bestLen)

    $key = "$rel|$ln|$col|$check|$msg"
    if ($seen.ContainsKey($key)) { return }
    $seen[$key] = $true

    $finding = '  <finding file="{0}" line="{1}" column="{2}" check="{3}" severity="{4}" message="{5}"/>' -f `
        (ConvertTo-EscapedXmlAttribute $rel), $ln, $col,
        (ConvertTo-EscapedXmlAttribute $check), $sev,
        (ConvertTo-EscapedXmlAttribute $msg)
    if (-not $byModule.ContainsKey($best)) { $byModule[$best] = @() }
    $byModule[$best] += $finding
    $total++
}

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
foreach ($mod in $moduleDirs) {
    if (-not $byModule.ContainsKey($mod)) { continue }
    $dir = Join-Path $mod 'target'
    if (-not (Test-Path $dir)) {
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
    }
    $out = Join-Path $dir $ReportName
    $lines = @('<?xml version="1.0" encoding="UTF-8"?>', '<error-prone>') +
        $byModule[$mod] + @('</error-prone>')
    [System.IO.File]::WriteAllLines($out, $lines, $utf8NoBom)
    Write-Host ("captured {0} finding(s) -> {1}" -f $byModule[$mod].Count, $out)
}

if ($total -eq 0) {
    Write-Host 'no Error Prone / javac diagnostics captured'
}
if ($unmatched -gt 0) {
    Write-Host ("note: {0} diagnostic(s) outside any known module directory were ignored" -f $unmatched)
}
if (-not $Log -and $buildStatus -ne 0) {
    Write-Host ("note: the Maven build finished with status {0} (captured diagnostics are still converted)" -f $buildStatus)
}

Remove-Item $workLog -Force -ErrorAction SilentlyContinue