param([string]$RuntimeRoot='D:/CodexRuntime/jiayu-emulator',[switch]$Visible)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'dev.ps1')
$env:ANDROID_HOME=Join-Path $RuntimeRoot 'sdk'
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
$env:ANDROID_AVD_HOME=Join-Path $RuntimeRoot 'avd'
$emulator=Join-Path $env:ANDROID_HOME 'emulator/emulator.exe'
if(!(Test-Path -LiteralPath $emulator)){throw 'Install the official emulator and API35 Google APIs x86_64 image first; see DEVELOPMENT.md.'}
if(!(Test-Path -LiteralPath (Join-Path $env:ANDROID_AVD_HOME 'jiayu-api35.ini'))){throw 'Create jiayu-api35 with avdmanager first; see DEVELOPMENT.md.'}
$arguments=@('-avd','jiayu-api35','-port','5554','-no-snapshot','-no-boot-anim','-gpu','swiftshader','-memory','3072','-cores','4','-no-audio')
if(!$Visible){$arguments+='-no-window'}
Start-Process -FilePath $emulator -ArgumentList $arguments -WindowStyle Hidden -RedirectStandardOutput (Join-Path $projectRoot '.dev/emulator.log') -RedirectStandardError (Join-Path $projectRoot '.dev/emulator-error.log')
Write-Output 'Started emulator-5554. Use the project adb with -s emulator-5554; never select the phone implicitly.'
