$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
if (Test-Path -LiteralPath '.local') {throw 'Already initialized. Keep the existing key.'}
New-Item -ItemType Directory -Path '.local' | Out-Null
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 32
$rng.GetBytes($bytes)
$rng.Dispose()
[System.IO.File]::WriteAllText((Join-Path $PSScriptRoot '.local\pass'),[Convert]::ToBase64String($bytes))
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -alias boosty2 -dname 'CN=Oprawa Boosty 2 Local Test' -keyalg RSA -keysize 3072 -validity 10000 -storetype PKCS12 -keystore '.local\tv.jks' -storepass:file '.local\pass'
if ($LASTEXITCODE -ne 0) {throw 'Failed to generate local test key'}
