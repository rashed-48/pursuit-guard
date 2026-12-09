# Refreshes the offline Bangladesh tower map from OpenCelliD, then rebuild the app with build.ps1.
# Token is read from celldata\token.txt (your OpenCelliD access token; keep it private).
$root = Split-Path $PSScriptRoot -Parent
$token = (Get-Content "$root\celldata\token.txt" -Raw).Trim()
$gz = "$root\celldata\470.csv.gz"
Invoke-WebRequest -UseBasicParsing -TimeoutSec 180 -OutFile $gz `
    -Uri "https://opencellid.org/ocid/downloads?token=$token&type=mcc&file=470.csv.gz"
$in = [System.IO.File]::OpenRead($gz)
$z = New-Object System.IO.Compression.GZipStream($in, [System.IO.Compression.CompressionMode]::Decompress)
$out = [System.IO.File]::Create("$root\celldata\470.csv"); $z.CopyTo($out); $out.Close(); $z.Close(); $in.Close()
Write-Host "Updated tower data. Now run build.ps1 and install."
