param([Parameter(Mandatory)][string] $Apk)
$ErrorActionPreference = 'Stop'
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
try {
    $variants = @{
        'arm64-v8a' = @('android_armv8.0_1', 'android_armv8.2_1', 'android_armv8.2_2', 'android_armv8.6_1')
        'x86_64' = @('x64', 'sse42', 'sandybridge', 'haswell')
    }
    foreach ($abi in $variants.Keys) {
        $names = @('libqwen3_tts_jni.so', 'libggml.so', 'libggml-base.so', 'libc++_shared.so', 'libomp.so')
        $names += $variants[$abi] | ForEach-Object { "libggml-cpu-$_.so" }
        foreach ($name in $names) {
            $entry = $archive.GetEntry("lib/$abi/$name")
            if ($null -eq $entry -or $entry.Length -eq 0) { throw "APK is missing lib/$abi/$name" }
        }
        Write-Host "${abi}: dispatcher, supported kernels, fallback, and dependencies present"
    }
    $weights = @($archive.Entries | Where-Object FullName -Like 'assets/models/*.gguf')
    if ($weights.Count -ne 2) { throw "Expected one set of model weights, found $($weights.Count) GGUF files" }
} finally {
    $archive.Dispose()
}
