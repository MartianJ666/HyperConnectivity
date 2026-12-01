# Signing values are read by Gradle from XMCONNECT_* environment variables.
# Never place a keystore or password file in the repository.
$ErrorActionPreference = 'Stop'
$Root = Split-Path $PSScriptRoot
foreach ($Name in @('XMCONNECT_KEYSTORE', 'XMCONNECT_STORE_PASSWORD', 'XMCONNECT_KEY_ALIAS', 'XMCONNECT_KEY_PASSWORD')) {
    if (-not [Environment]::GetEnvironmentVariable($Name)) { throw "Missing signing variable: $Name" }
}
Push-Location $Root
try {
    & ./gradlew.bat --no-daemon :native-ui:assembleRelease --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Release build failed.' }
    Write-Output 'APK: native-ui/build/outputs/apk/release/native-ui-release.apk'
} finally { Pop-Location }
