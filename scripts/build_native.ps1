$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$env:PATH = "$HOME/.cargo/bin;$env:PATH"
$env:ANDROID_NDK_HOME = "$env:ANDROID_HOME/ndk/28.2.13676358"
$llvm = "$env:ANDROID_NDK_HOME/toolchains/llvm/prebuilt/windows-x86_64/bin"
# The Rust toolchain is pinned by rust-toolchain.toml at the repository root.
# --locked keeps rebuilds on the exact dependency graph in Cargo.lock, and the
# checked-in archives are verified against third_party/tinyasr/SHA256SUMS.
Push-Location "$root/third_party/tinyasr"
try {
    rustup target add aarch64-linux-android x86_64-linux-android
    rustup target add armv7-linux-androideabi
    $env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = "$llvm/aarch64-linux-android24-clang.cmd"
    cargo build --release --target aarch64-linux-android --features c-api --locked
    if ($LASTEXITCODE -ne 0) { throw "ARM64 native build failed" }
    $env:CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER = "$llvm/armv7a-linux-androideabi24-clang.cmd"
    $env:RUSTFLAGS = "-C target-feature=+neon"
    cargo build --release --target armv7-linux-androideabi --features c-api --locked
    if ($LASTEXITCODE -ne 0) { throw "ARMv7 native build failed" }
    Remove-Item Env:RUSTFLAGS
    $env:CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER = "$llvm/x86_64-linux-android24-clang.cmd"
    cargo build --release --target x86_64-linux-android --features c-api --locked
    if ($LASTEXITCODE -ne 0) { throw "x86_64 native build failed" }
} finally { Pop-Location }
& "$root/scripts/copy_native.ps1"
