$ErrorActionPreference = 'Stop'
$Root = Split-Path $PSScriptRoot
$Out = Join-Path $Root 'build/jvm-tests'
$JavaBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else { '' }
$Javac = if ($JavaBin) { Join-Path $JavaBin 'javac' } else { 'javac' }
$Java = if ($JavaBin) { Join-Path $JavaBin 'java' } else { 'java' }
$Sources = @(
    'src/local/tabletshare/FileTransfer.java',
    'src/local/tabletshare/ShareDeviceProfile.java',
    'src/local/tabletshare/lyra/LyraProtocol.java',
    'src/local/tabletshare/lyra/LyraChannel.java',
    'src/local/tabletshare/lyra/LyraAuth.java',
    'src/local/tabletshare/lyra/LyraAccountAuth.java',
    'src/local/tabletshare/lyra/LyraDesktopProtocol.java',
    'src/local/tabletshare/lyra/DesktopRemoteState.java',
    'src/local/tabletshare/lyra/DesktopApps.java',
    'src/local/tabletshare/lyra/LyraExpress.java',
    'src/local/tabletshare/account/AccountHttp.java',
    'src/local/tabletshare/account/MiCredential.java',
    'src/local/tabletshare/account/DeviceCsr.java',
    'src/local/tabletshare/account/IdmEnvelope.java'
)
$Tests = @(
    'TransferSmoke', 'CommitSmoke', 'SplitCertificateSmoke', 'HeartbeatSmoke',
    'local.tabletshare.ShareDeviceProfileSmoke',
    'local.tabletshare.lyra.DesktopProtocolSmoke',
    'local.tabletshare.lyra.DesktopFeaturesSmoke',
    'local.tabletshare.lyra.LyraExpressSmoke',
    'local.tabletshare.lyra.AccountPairSmoke', 'AccountSmoke'
)
New-Item -ItemType Directory -Force "$Out/classes" | Out-Null
$InputFiles = $Sources | ForEach-Object { Join-Path $Root $_ }
$InputFiles += Get-ChildItem "$Root/tests" -Recurse -Filter '*.java' | ForEach-Object FullName
& $Javac -encoding UTF-8 --release 11 -d "$Out/classes" @InputFiles
if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
foreach ($Test in $Tests) {
    Write-Output "Running $Test"
    & $Java -cp "$Out/classes" $Test
    if ($LASTEXITCODE -ne 0) { throw "Test failed: $Test" }
}
Write-Output "All $($Tests.Count) JVM smoke suites passed."
