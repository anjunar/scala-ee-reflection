@echo off
rem Stub, not a compiler: clang/LLVM is not installed on this machine (docs/platforms/spike.md).
rem It answers the version query the Scala Native toolchain makes first, and fails on every real call, so that NIR
rem linking, optimisation and LLVM IR generation run and the build stops at the first compilation.
if "%~1"=="--version" (
  echo clang version 17.0.0 [no-clang stub, not a compiler]
  echo Target: x86_64-pc-windows-msvc
  exit /b 0
)
echo [no-clang stub] clang %* 1>&2
exit /b 1
