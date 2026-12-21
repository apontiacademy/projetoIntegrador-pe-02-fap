# Gera apenas os segredos ausentes ou de exemplo no .env da raiz.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$file = Join-Path $root '.env'
$source = if (Test-Path $file) { $file } else { Join-Path $root '.env.example' }
$original = [IO.File]::ReadAllText($source)
$content = $original
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    foreach ($key in 'POSTGRES_PASSWORD','APP_SIGNING_KEY','APP_ENCRYPTION_KEY') {
        $pattern = "(?m)^$key=(?:change_me_local_only)?(?=\r?$)"
        if ($content -notmatch "(?m)^$key=") {
            $content = $content.TrimEnd() + "`n$key=`n"
        }
        if ($content -match $pattern) {
            $bytes = New-Object byte[] 32
            $rng.GetBytes($bytes)
            $value = [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
            $content = $content -replace $pattern, "$key=$value"
        }
    }
    if ($content -cne $original) {
        [IO.File]::WriteAllText($file, $content, [Text.UTF8Encoding]::new($false))
    }
} finally {
    $rng.Dispose()
}
