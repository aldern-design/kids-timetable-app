param(
    [switch]$Setup,
    [switch]$AcceptSdkLicenses
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$sharedPreinstalledTools = Join-Path $env:USERPROFILE 'source\vscode repos\copilot-worktrees\wikiBuddhism\aldern-design-reimagined-dollop\LengYanJingApp\.tools'
$localTools = Join-Path $PSScriptRoot '.tools'

if (-not $Setup -and $env:KIDS_TIMETABLE_TOOLS_DIR -and (Test-Path $env:KIDS_TIMETABLE_TOOLS_DIR)) {
    $tools = $env:KIDS_TIMETABLE_TOOLS_DIR
} elseif (-not $Setup -and (Test-Path "$sharedPreinstalledTools\jdk\bin\java.exe") -and (Test-Path "$sharedPreinstalledTools\sdk") -and (Test-Path "$sharedPreinstalledTools\gradle-8.9\bin\gradle.bat")) {
    $tools = $sharedPreinstalledTools
} else {
    $tools = $localTools
}

function Fetch($url, $destination) {
    & curl.exe --fail --location --silent --show-error --connect-timeout 30 --max-time 900 $url --output $destination
    if ($LASTEXITCODE -ne 0) { throw "下载失败：$url" }
}

if ($Setup) {
    New-Item -ItemType Directory -Force $tools | Out-Null
    if (-not (Test-Path "$tools\jdk\bin\java.exe")) {
        Fetch 'https://aka.ms/download-jdk/microsoft-jdk-17.0.17-windows-x64.zip' "$tools\jdk.zip"
        Expand-Archive "$tools\jdk.zip" "$tools\jdk-unpack" -Force
        Move-Item (Get-ChildItem "$tools\jdk-unpack" -Directory | Select-Object -First 1).FullName "$tools\jdk"
        Remove-Item "$tools\jdk.zip" -Force
    }
    if (-not (Test-Path "$tools\sdk\cmdline-tools\latest\bin\sdkmanager.bat")) {
        Fetch 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' "$tools\android.zip"
        Expand-Archive "$tools\android.zip" "$tools\android-unpack" -Force
        New-Item -ItemType Directory -Force "$tools\sdk\cmdline-tools" | Out-Null
        Move-Item "$tools\android-unpack\cmdline-tools" "$tools\sdk\cmdline-tools\latest"
        Remove-Item "$tools\android.zip" -Force
    }
    if (-not (Test-Path "$tools\gradle-8.9\bin\gradle.bat")) {
        Fetch 'https://services.gradle.org/distributions/gradle-8.9-bin.zip' "$tools\gradle.zip"
        Fetch 'https://services.gradle.org/distributions/gradle-8.9-bin.zip.sha256' "$tools\gradle.sha256"
        $expected = (Get-Content "$tools\gradle.sha256" -Raw).Trim()
        if ((Get-FileHash "$tools\gradle.zip" -Algorithm SHA256).Hash -ine $expected) { throw 'Gradle SHA-256 校验失败' }
        Expand-Archive "$tools\gradle.zip" $tools -Force
        Remove-Item "$tools\gradle.zip" -Force
    }
}

$env:JAVA_HOME = "$tools\jdk"
$env:ANDROID_HOME = "$tools\sdk"
$env:ANDROID_SDK_ROOT = "$tools\sdk"
$env:GRADLE_USER_HOME = "$tools\gradle-home"
$env:ANDROID_USER_HOME = "$tools\android-user"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

if (-not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    throw '缺少本地 JDK 17；请执行 .\build-local.ps1 -Setup -AcceptSdkLicenses 初始化工具链。'
}

$keystorePath = Join-Path $tools 'debug.keystore'
if (-not (Test-Path $keystorePath)) {
    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore $keystorePath -storepass android -keypass android -alias androiddebugkey -dname 'CN=Android Debug,O=Android,C=US' -keyalg RSA -keysize 2048 -validity 10000
    if ($LASTEXITCODE -ne 0) { throw '本地开发签名生成失败' }
}

if ($Setup) {
    if (-not $AcceptSdkLicenses) { throw '首次安装 Android SDK 前需传入 -AcceptSdkLicenses 明确接受许可。' }
    1..100 | ForEach-Object { 'y' } | & "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat" --licenses
    if ($LASTEXITCODE -ne 0) { throw 'Android SDK 许可未接受' }
    & "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat" 'platforms;android-35' 'build-tools;35.0.0' 'platform-tools'
    if ($LASTEXITCODE -ne 0) { throw 'Android SDK 组件安装失败' }
}

Write-Output "Using toolchain at: $tools"
& "$tools\gradle-8.9\bin\gradle.bat" --no-daemon --console=plain "-PdebugKeystorePath=$keystorePath" :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
if ($LASTEXITCODE -ne 0) { throw '单元测试、APK 构建或 Lint 检查失败' }

$apkSource = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path $apkSource)) { throw "未找到生成的 APK：$apkSource" }

$distDir = Join-Path $PSScriptRoot 'dist'
New-Item -ItemType Directory -Force $distDir | Out-Null
$apkDest = Join-Path $distDir 'KidsTimetableApp-debug.apk'
Copy-Item -LiteralPath $apkSource -Destination $apkDest -Force
Write-Output "APK 已输出至: $apkDest"
