@echo off
REM Usage: run-windows-collector.bat http://192.168.1.25:8081 YOUR_PAIRING_TOKEN [WINDOWS-LAPTOP-01]
if "%~1"=="" (
  echo Usage: %~nx0 ^<SERVER_URL^> ^<AGENT_TOKEN^> [DEVICE_ID]
  exit /b 1
)
if "%~2"=="" (
  echo Usage: %~nx0 ^<SERVER_URL^> ^<AGENT_TOKEN^> [DEVICE_ID]
  exit /b 1
)
set DEVICE_ID_ARG=
if not "%~3"=="" set DEVICE_ID_ARG=--device-id=%~3
java -jar "%~dp0target\windows-telemetry-collector.jar" --server-url=%~1 --token=%~2 %DEVICE_ID_ARG%
