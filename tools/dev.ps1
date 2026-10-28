# Dot-source this file to use the project-local Windows development environment.
$projectRoot = Split-Path -Parent $PSScriptRoot
$env:JAVA_HOME = Join-Path $projectRoot '.dev\jdk-17'
$env:ANDROID_HOME = Join-Path $projectRoot '.dev\android-sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = Join-Path $projectRoot '.dev\gradle-user-home'
$env:ANDROID_USER_HOME = Join-Path $projectRoot '.dev\android-user-home'
$env:ANDROID_AVD_HOME = Join-Path $projectRoot '.dev\avd'
$env:VIRTUAL_ENV = Join-Path $projectRoot '.venv'
$env:PATH = "$env:VIRTUAL_ENV\Scripts;$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:ANDROID_HOME\cmdline-tools\latest\bin;$env:PATH"
# Gradle's JVM does not read HTTP_PROXY / HTTPS_PROXY itself. Keep machine-specific
# proxy configuration in the ignored local Gradle home, including any credentials.
New-Item -ItemType Directory -Force $env:GRADLE_USER_HOME | Out-Null
$proxyProperties = @()
foreach ($scheme in @('http', 'https')) {
    $proxyValue = [Environment]::GetEnvironmentVariable($scheme.ToUpperInvariant() + '_PROXY')
    if ($proxyValue) {
        $proxyUri = [Uri]$proxyValue
        $proxyProperties += "systemProp.$scheme.proxyHost=$($proxyUri.Host)"
        $proxyProperties += "systemProp.$scheme.proxyPort=$($proxyUri.Port)"
        if ($proxyUri.UserInfo) {
            throw 'Authenticated build proxies require manual local Gradle configuration.'
        }
    }
}
if ($proxyProperties.Count -gt 0) {
    $proxyProperties += 'systemProp.http.nonProxyHosts=localhost|127.*'
    $proxyProperties | Set-Content -LiteralPath (Join-Path $env:GRADLE_USER_HOME 'gradle.properties') -Encoding ascii
}
