# Gradle 8.10.2 bootstrap. Requires JDK 17+ and Android SDK 35.
$ErrorActionPreference = 'Stop'
$ProjectDir = $PSScriptRoot
$Version = '8.10.2'
$ToolsDir = Join-Path $ProjectDir '.tools'
$GradleDir = Join-Path $ToolsDir "gradle-$Version"
$GradleBin = Join-Path $GradleDir 'bin\gradle.bat'
if (!(Test-Path $GradleBin)) {
    New-Item -ItemType Directory -Force -Path $ToolsDir | Out-Null
    $Archive = Join-Path $ToolsDir "gradle-$Version-bin.zip"
    $Url = "https://services.gradle.org/distributions/gradle-$Version-bin.zip"
    Invoke-WebRequest -Uri $Url -OutFile $Archive
    $Expected = ((Invoke-WebRequest -Uri "$Url.sha256").Content).Trim()
    $Actual = (Get-FileHash -Algorithm SHA256 -Path $Archive).Hash
    if ($Actual -ine $Expected) { throw 'Gradle checksum mismatch; refusing to execute.' }
    Expand-Archive -Path $Archive -DestinationPath $ToolsDir -Force
    Remove-Item $Archive
}
& $GradleBin -p $ProjectDir @args
exit $LASTEXITCODE
