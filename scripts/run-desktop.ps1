# Runs the Nuvio Sift desktop app from source on Windows (fetches the runtime files first).
$ErrorActionPreference = "Stop"
& "$PSScriptRoot\fetch-desktop-runtime.ps1" -LocalDev
$env:JAVA_TOOL_OPTIONS = "-Djava.net.preferIPv4Stack=true"
Set-Location "$PSScriptRoot\..\NuvioDesktop"
& .\gradlew.bat :composeApp:run --no-configuration-cache @args
