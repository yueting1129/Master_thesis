param(
    [ValidateSet('audit','train','test','validate')][string]$Mode = 'audit',
    [string]$InputDirectory = 'output_summary',
    [string]$OutputDirectory = 'surrogate_output'
)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Force target/classes | Out-Null
    $sourceFiles = Get-ChildItem -LiteralPath src/main/java -Filter *.java -Recurse | ForEach-Object FullName
    & javac -encoding UTF-8 --release 21 -d target/classes $sourceFiles
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
    if ($Mode -eq 'test') {
        $testFiles = Get-ChildItem -LiteralPath src/test/java -Filter *.java -Recurse | ForEach-Object FullName
        & javac -encoding UTF-8 --release 21 -cp target/classes -d target/classes $testFiles
        if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed' }
        & java -ea '-Djava.awt.headless=true' -cp target/classes org.matsim.surrogate.SelfTest
    } elseif ($Mode -eq 'validate') {
        & java '-Djava.awt.headless=true' -cp target/classes org.matsim.surrogate.GroupValidation $InputDirectory (Join-Path $OutputDirectory 'group_validation')
    } else {
        & java '-Djava.awt.headless=true' -cp target/classes org.matsim.surrogate.Main $Mode $InputDirectory $OutputDirectory
    }
    if ($LASTEXITCODE -ne 0) { throw "Java process failed ($LASTEXITCODE)" }
} finally { Pop-Location }
