param([string]$PackageName = 'rf-calibration-1.0.0')
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if ($PackageName -notmatch '^[a-zA-Z0-9._-]+$' -or $PackageName -eq '.' -or $PackageName -eq '..') { throw 'Invalid package name' }
    if (-not (Get-Content surrogate_output/run_status.txt -Raw).StartsWith('COMPLETED train')) { throw 'A completed training run is required' }
    $packageRoot = Join-Path $PSScriptRoot "dist/$PackageName"
    if (Test-Path -LiteralPath $packageRoot) { throw "Package already exists; choose a new PackageName: $packageRoot" }
    foreach ($folder in 'lib','model','metadata','examples') { New-Item -ItemType Directory -Path (Join-Path $packageRoot $folder) -Force | Out-Null }
    $classDir = Join-Path $PSScriptRoot "target/package-classes-$PackageName"
    New-Item -ItemType Directory -Path $classDir -Force | Out-Null
    $sources = Get-ChildItem -LiteralPath src/main/java -Filter *.java -Recurse | ForEach-Object FullName
    & javac -encoding UTF-8 --release 21 -d $classDir $sources
    if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
    & jar --create --file (Join-Path $packageRoot 'lib/random-forest-surrogate-1.0.0.jar') -C $classDir .
    if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed' }
    Copy-Item -LiteralPath surrogate_output/final_forest.ser -Destination (Join-Path $packageRoot 'model')
    foreach ($name in 'calibration_contract.properties','model_settings.json','input_checksums.csv','evaluation_metrics.csv') { Copy-Item -LiteralPath (Join-Path 'surrogate_output' $name) -Destination (Join-Path $packageRoot 'metadata') }
    Copy-Item -LiteralPath surrogate_output/run_status.txt -Destination (Join-Path $packageRoot 'metadata/training_run_status.txt')
    Copy-Item -LiteralPath packaging/README.md -Destination $packageRoot
    Copy-Item -LiteralPath packaging/Example.java,packaging/VerifyPackage.java -Destination (Join-Path $packageRoot 'examples')
    $data = Import-Csv surrogate_output/dataset_cleaned.csv
    $features = 'waitingPt','constant.car','marginalUtilityOfTraveling_util_hr.car','marginalUtilityOfTraveling_util_hr.pt','constant.pt','marginalUtilityOfTraveling_util_hr.walk'
    $rangeRows = for ($i=0; $i -lt $features.Count; $i++) {
        $name = $features[$i]
        $stats = $data | ForEach-Object { [double]::Parse($_.$name,[Globalization.CultureInfo]::InvariantCulture) } | Measure-Object -Minimum -Maximum
        [pscustomobject]@{ input_position=$i+1;feature=$name;minimum=$stats.Minimum.ToString('R',[Globalization.CultureInfo]::InvariantCulture);maximum=$stats.Maximum.ToString('R',[Globalization.CultureInfo]::InvariantCulture) }
    }
    $rangeRows | Export-Csv -NoTypeInformation -Encoding UTF8 -LiteralPath (Join-Path $packageRoot 'metadata/feature_ranges.csv')
    Push-Location $packageRoot
    try {
        $exampleOutput = & java -cp lib/random-forest-surrogate-1.0.0.jar examples/Example.java
        if ($LASTEXITCODE -ne 0) { throw 'Packaged example failed' }
        $exampleOutput | Set-Content -Encoding UTF8 expected_example_output.txt
        $checks = & java -cp lib/random-forest-surrogate-1.0.0.jar examples/VerifyPackage.java
        if ($LASTEXITCODE -ne 0) { throw 'Packaged checks failed' }
        $checks | Set-Content -Encoding UTF8 verification.txt
        $checks
    } finally { Pop-Location }
    if ((Get-FileHash surrogate_output/final_forest.ser).Hash -ne (Get-FileHash (Join-Path $packageRoot 'model/final_forest.ser')).Hash) { throw 'Model checksum mismatch' }
    $hashRows = Get-ChildItem -LiteralPath $packageRoot -File -Recurse | Sort-Object FullName | ForEach-Object {
        [pscustomobject]@{path=$_.FullName.Substring($packageRoot.Length+1);sha256=(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash}
    }
    $hashRows | Export-Csv -NoTypeInformation -Encoding UTF8 -LiteralPath (Join-Path $packageRoot 'SHA256SUMS.csv')
    $archive = "$packageRoot.zip"
    Compress-Archive -LiteralPath $packageRoot -DestinationPath $archive
    Write-Output "Created $archive"
} finally { Pop-Location }
