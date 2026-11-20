param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$Tasks = @('assembleDebug', 'lintDebug')
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$jdkCandidates = @($env:JAVA_HOME, 'C:\Android Studio\jbr', "$env:ProgramFiles\Android\Android Studio\jbr")
$buildJdk = $jdkCandidates | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin\java.exe')) } | Select-Object -First 1
if (!$buildJdk) { throw '未找到 Java。请安装 Android Studio 或设置 JAVA_HOME。' }
$previousJava = $env:JAVA_HOME
$previousGradleOptions = $env:GRADLE_OPTS
try {
    $env:JAVA_HOME = $buildJdk
    # Gradle's HTTP client needs explicit proxy properties, even when Windows uses a proxy.
    # Keep this local to the command, including the first Gradle Wrapper download.
    $repositoryUri = [Uri]'https://dl.google.com'
    $systemProxy = [System.Net.WebRequest]::GetSystemWebProxy()
    $buildProxy = $systemProxy.GetProxy($repositoryUri)
    if (!$systemProxy.IsBypassed($repositoryUri) -and $buildProxy.Host -match '^[a-zA-Z0-9.-]+$' -and $buildProxy.Port -gt 0) {
        $proxyOptions = @(
            "-Dhttp.proxyHost=$($buildProxy.Host)", "-Dhttp.proxyPort=$($buildProxy.Port)",
            "-Dhttps.proxyHost=$($buildProxy.Host)", "-Dhttps.proxyPort=$($buildProxy.Port)"
        )
        $env:GRADLE_OPTS = (($proxyOptions -join ' ') + ' ' + $previousGradleOptions).Trim()
    }
    Push-Location $projectRoot
    try {
        & '.\gradlew.bat' @Tasks
        $buildExitCode = $LASTEXITCODE
    } finally { Pop-Location }
} finally {
    $env:JAVA_HOME = $previousJava
    $env:GRADLE_OPTS = $previousGradleOptions
}
exit $buildExitCode
