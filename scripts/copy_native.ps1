$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$native = Join-Path $root "third_party/tinyasr"
$targets = @{
    "aarch64-linux-android" = "arm64-v8a"
    "armv7-linux-androideabi" = "armeabi-v7a"
    "x86_64-linux-android" = "x86_64"
}
foreach ($target in $targets.Keys) {
    $abi = $targets[$target]
    $dest = Join-Path $root "app/src/main/cpp/tinyasr/$abi"
    New-Item -ItemType Directory -Force -Path $dest | Out-Null
    Copy-Item "$native/target/$target/release/libtinyasr.a" "$dest/libtinyasr.a" -Force
    Write-Host "Copied $target -> $abi"
}
Copy-Item "$native/include/tinyasr.h" "$root/app/src/main/cpp/tinyasr/include/tinyasr.h" -Force
