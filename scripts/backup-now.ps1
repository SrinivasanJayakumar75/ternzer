param([string]$OutDir = "backups")
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$path = Join-Path $OutDir "ternzer-$stamp.sql.gz"
$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = "docker"
$psi.Arguments = "compose exec -T postgres pg_dump --clean --if-exists -U dp -d dp"
$psi.RedirectStandardOutput = $true
$psi.UseShellExecute = $false
$proc = [System.Diagnostics.Process]::Start($psi)
$out = [System.IO.File]::Create($path)
$gzip = New-Object System.IO.Compression.GZipStream($out, [System.IO.Compression.CompressionMode]::Compress)
$proc.StandardOutput.BaseStream.CopyTo($gzip)
$gzip.Dispose()
$out.Dispose()
$proc.WaitForExit()
if ($proc.ExitCode -ne 0) { throw "pg_dump failed with exit code $($proc.ExitCode)" }
Write-Host "backup written to $path"
