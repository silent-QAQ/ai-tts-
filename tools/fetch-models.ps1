#Requires -Version 7.0
param([string]$Mirror = 'https://hf-mirror.com')
$ErrorActionPreference = 'Stop'
$assets = Join-Path $PSScriptRoot '../app/src/main/assets/models'
$null = New-Item -ItemType Directory -Path $assets -Force
$revision = 'b7ee2e8c7459c3bea99da23e3d178125a7d1713c'
$models = @{
    'qwen-talker-0.6b-base-Q4_K_M.gguf' = '4B468EC7B1F62B90EF4CA316C0AA57DEADFD54B2CF9651703EA753CEDAF04226'
    'qwen-tokenizer-12hz-Q4_K_M.gguf' = 'CF3788B4D50AAA665FB6E57C170396AAE03A3555FEA52D2B5D0CDA902D658039'
}
foreach ($name in $models.Keys) {
    $file = Join-Path $assets $name
    if ((Test-Path -LiteralPath $file) -and (Get-FileHash -LiteralPath $file).Hash -eq $models[$name]) {
        Write-Host "Verified $name"
        continue
    }
    $temp = "$file.partial"
    foreach ($site in (@($Mirror, 'https://huggingface.co') | Select-Object -Unique)) {
        $url = "$site/Serveurperso/Qwen3-TTS-GGUF/resolve/$revision/$name"
        curl --fail --location --retry 2 --connect-timeout 20 --output $temp $url
        if ($LASTEXITCODE -eq 0 -and (Get-FileHash -LiteralPath $temp).Hash -eq $models[$name]) {
            Move-Item -LiteralPath $temp -Destination $file -Force
            break
        }
    }
    if (!(Test-Path -LiteralPath $file) -or (Get-FileHash -LiteralPath $file).Hash -ne $models[$name]) {
        throw "Download or SHA-256 verification failed for $name"
    }
}
