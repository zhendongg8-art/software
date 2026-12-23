param([string]$Serial = 'emulator-5554')
$ErrorActionPreference = 'Stop'
$projectDir = Split-Path $PSScriptRoot -Parent
Push-Location $projectDir
try {
    if (-not $env:JAVA_HOME -and (Test-Path 'D:\xiazai\Android Studio Setup\jbr\bin\java.exe')) {
        $env:JAVA_HOME = 'D:\xiazai\Android Studio Setup\jbr'
    }
    $adbPath = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
    & $adbPath -s $Serial shell input keyevent 224
    & $adbPath -s $Serial shell wm dismiss-keyguard
    & $adbPath -s $Serial shell svc power stayon true
    $sourceDir = Join-Path $projectDir 'build\design-qa-sources'
    New-Item -ItemType Directory -Path $sourceDir -Force | Out-Null
    foreach ($name in @('DesignNavigationTest', 'VisualPresentationTest')) {
        Copy-Item -LiteralPath "app\src\androidTest\java\com\example\studyflow\$name.kt" -Destination $sourceDir
    }
    $initScript = Join-Path $projectDir 'build\design-qa.init.gradle'
    @'
gradle.afterProject { project, state ->
    if (project.path == ':app') {
        def sources = project.rootProject.file('build/design-qa-sources')
        project.android.sourceSets.getByName('androidTest').java.setSrcDirs([sources])
        project.android.sourceSets.getByName('androidTest').kotlin.setSrcDirs([sources])
    }
}
'@ | Set-Content -LiteralPath $initScript -Encoding utf8
    # Existing unrelated tests reference removed APIs. Isolate these two suites without changing them.
    $env:ANDROID_SERIAL = $Serial
    & .\gradlew.bat :app:connectedDebugAndroidTest --init-script $initScript --no-configuration-cache `
        '-Pandroid.testInstrumentationRunnerArguments.class=com.example.studyflow.DesignNavigationTest,com.example.studyflow.VisualPresentationTest' --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Device tests failed; see app/build/reports/androidTests/connected/debug.' }
    $reports = Get-ChildItem 'app\build\outputs\androidTest-results\connected' -Recurse -Filter 'TEST-*.xml'
    $total = 0
    foreach ($reportFile in $reports) {
        [xml]$report = Get-Content -LiteralPath $reportFile.FullName -Raw
        foreach ($suite in $report.SelectNodes('//testsuite')) {
            $total += [int]$suite.tests
            if ([int]$suite.failures -gt 0 -or [int]$suite.errors -gt 0) { throw 'A test failed.' }
        }
    }
    if ($total -ne 11) { throw "Expected 11 tests, got $total. An empty test report is not a pass." }
    Write-Host 'Verified 11 design and visual interaction tests.'
} finally {
    Pop-Location
}
