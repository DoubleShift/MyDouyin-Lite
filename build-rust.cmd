@echo off
set PATH=D:\Dev\Lib\AndroidSdk\ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin;%PATH%
set CC_aarch64_linux_android=aarch64-linux-android26-clang.cmd
cd /d D:\Dev\Github\atomcode\mydouyin-app\rust-core
cargo build --release --target aarch64-linux-android