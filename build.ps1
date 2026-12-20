#requires -Version 7.0
param(
    [string]$Player = $(if ($env:SPW_DIR) { $env:SPW_DIR } else { 'C:\Program Files (x86)\Steam\steamapps\common\Salt Player for Windows' }),
    [string]$Jdk = $env:JAVA_HOME,
    [string[]]$Samples = @(),
    [switch]$Render
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$runtime = Join-Path $Player 'app\ffmpeg-x64.dll'
if (!(Test-Path -LiteralPath $runtime -PathType Leaf)) { throw '请用 -Player 指定 SPW 1.20.0 安装目录。' }
if (!(Select-String -LiteralPath (Join-Path $Player 'app\Salt Player for Windows.cfg') -Pattern 'jpackage\.app-version=1\.20\.0$')) {
    throw '只适用于 SPW 1.20.0。请先复核新版本的歌单和侧栏接口。'
}
if (!$Jdk) {
    $javacCmd = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javacCmd) { $Jdk = $javacCmd.Source | Split-Path | Split-Path }
    else { throw '未找到 JDK 25，请设置 JAVA_HOME 或通过 -Jdk 指定 JDK 25 目录。' }
}
$compiler = Join-Path $Jdk 'bin\javac.exe'
$java = Join-Path $Jdk 'bin\java.exe'
# 每次使用全新的临时目录，避免混入旧版 class、测试样本或无关本地文件。
$tmp = Join-Path ([IO.Path]::GetTempPath()) ('salt-txt-' + [guid]::NewGuid().ToString('N'))
$stage = Join-Path $tmp 'stage'
$classes = Join-Path $stage 'classes'
$tests = Join-Path $tmp 'tests'
New-Item -ItemType Directory -Path "$classes\META-INF",$tests | Out-Null
$src = @(Get-ChildItem -LiteralPath "$PSScriptRoot\src\salt\txt" -File -Filter '*.java' | ForEach-Object FullName)
$specs = @(Get-ChildItem -LiteralPath "$PSScriptRoot\test\salt\txt" -File -Filter '*.java' | ForEach-Object FullName)
$flags = @('-J-Duser.language=en','-encoding','UTF-8','-proc:none','--release','25')
& $compiler @flags -cp $runtime -d $classes @src
if ($LASTEXITCODE) { throw '编译插件失败，请检查 JDK 25 和播放器版本。' }
& $compiler @flags -cp "$classes;$runtime" -d $tests @specs
if ($LASTEXITCODE) { throw '编译测试失败。' }
$vm = @('-Duser.language=en','-Dstdout.encoding=UTF-8',"-Djava.io.tmpdir=$tmp",'--enable-native-access=ALL-UNNAMED')
if ($Render) {
    $vm += @("-Dpreview.dir=$tmp","-Dskiko.library.path=$Player\app")
    Write-Output "窗口预览目录 $tmp"
}
foreach ($suite in 'ScriptFontsTest','PlaylistTextTest','AutoMatchTest','SimilarMatchTest','MobileSampleTest','PlaylistsTest','SidebarTest','NativePickerTest','TransferTest','AppearanceTest','ImportMenuSceneTest') {
    & $java @vm -cp "$tests;$classes;$runtime" "salt.txt.$suite" @Samples
    if ($LASTEXITCODE) { throw "$suite 失败。" }
}
$manifest = (Get-Content -Raw -Encoding utf8 -LiteralPath "$PSScriptRoot\resources\MANIFEST.MF").TrimEnd() -replace '\r?\n',[Environment]::NewLine

[IO.File]::WriteAllText("$classes\META-INF\MANIFEST.MF",$manifest+[Environment]::NewLine+[Environment]::NewLine)
$config = Join-Path $PSScriptRoot 'resources\preference_config.json'
$prefs = Get-Content -Raw -Encoding utf8 -LiteralPath $config | ConvertFrom-Json
if (($prefs.configs[0].preferences.on_click -join ',') -ne 'salt.txt.Plugin.openImport,salt.txt.Plugin.openAppend,salt.txt.Plugin.openExport') {
    throw '配置按钮与入口不匹配。'
}
Copy-Item -LiteralPath $config -Destination $classes
$id = [regex]::Match($manifest,'Plugin-Id: ([\w.]+)').Groups[1].Value
$version = [regex]::Match($manifest,'Plugin-Version: ([\d.]+)').Groups[1].Value
$filename = "plugin-$id-$version.spmod"
$archive = Join-Path $tmp $filename
[IO.Compression.ZipFile]::CreateFromDirectory($stage, $archive)
$savedLocalAppData = $env:LOCALAPPDATA
try {
    # 将模拟启停产生的诊断与真实播放器的日志隔离。
    $env:LOCALAPPDATA = $tmp
    & $java @vm -cp "$tests;$runtime" salt.txt.PackageTest $archive
} finally {
    $env:LOCALAPPDATA = $savedLocalAppData
}
if ($LASTEXITCODE) { throw '成品独立加载检查失败。' }
$destination = Join-Path $PSScriptRoot 'dist'
New-Item -ItemType Directory -Force -Path $destination | Out-Null
Copy-Item -LiteralPath $archive -Destination $destination -Force
Get-FileHash -LiteralPath "$destination\$filename" | Format-List Path,Hash
