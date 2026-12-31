param([string[]]$GradleArgs = @(':app:lintRelease', ':app:assembleRelease'))
$ErrorActionPreference = 'Stop'
$folder = Join-Path $env:USERPROFILE '.tingyu-signing'
$store = Join-Path $folder 'release.p12'
if (!(Test-Path -LiteralPath $store -PathType Leaf)) { throw 'Missing external Tingyu release keystore.' }
$password = Get-Content -LiteralPath (Join-Path $folder 'release.dpapi') | ConvertTo-SecureString
$oldStore = $env:TINGYU_SIGN_STORE
$oldPassword = $env:TINGYU_SIGN_PASSWORD
Push-Location (Split-Path $PSScriptRoot)
try {
    $env:TINGYU_SIGN_STORE = $store
    $env:TINGYU_SIGN_PASSWORD = [System.Net.NetworkCredential]::new('', $password).Password
    & .\gradlew.bat @GradleArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed ($LASTEXITCODE)" }
} finally {
    $env:TINGYU_SIGN_PASSWORD = $oldPassword
    $env:TINGYU_SIGN_STORE = $oldStore
    $password.Dispose()
    Pop-Location
}
