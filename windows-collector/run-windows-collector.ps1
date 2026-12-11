param(
    [Parameter(Mandatory = $true)][string]$ServerUrl,
    [Parameter(Mandatory = $true)][string]$Token,
    [string]$DeviceId = "WINDOWS-LAPTOP-01",
    [string]$DeviceName = $env:COMPUTERNAME
)

$jarPath = Join-Path $PSScriptRoot "target\windows-telemetry-collector.jar"
if (-not (Test-Path $jarPath)) {
    Write-Error "JAR not found at $jarPath. Run 'mvn clean package' inside windows-collector first."
    exit 1
}

java -jar $jarPath `
    "--server-url=$ServerUrl" `
    "--token=$Token" `
    "--device-id=$DeviceId" `
    "--device-name=$DeviceName"
