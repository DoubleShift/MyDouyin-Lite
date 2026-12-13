@echo off
REM Build Rust core (arm64), copy .so into jniLibs, then run gradle release build
set GRADLE=D:\Dev\Github\atomcode\mydouyin-app\.gradle-dist\gradle-8.14.3\bin\gradle.bat
cd /d D:\Dev\Github\atomcode\mydouyin-app\rust-core
call cargo build --release --target aarch64-linux-android
if errorlevel 1 (
  echo RUST-BUILD-FAILED
  exit /b 1
)
if not exist ..\app\src\main\jniLibs\arm64-v8a mkdir ..\app\src\main\jniLibs\arm64-v8a
copy /Y target\aarch64-linux-android\release\libmydouyin_rust.so ..\app\src\main\jniLibs\arm64-v8a\libmydouyin_rust.so
cd /d D:\Dev\Github\atomcode\mydouyin-app
call "%GRADLE%" :app:assembleRelease --no-daemon
if errorlevel 1 (
  echo GRADLE-BUILD-FAILED
  exit /b 1
)
echo APK-DONE