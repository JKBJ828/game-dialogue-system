param([ValidateSet('start','stop','status','build','restart-api')][string]$Action='start')
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
$local=Join-Path $root '.local'
$tools=Join-Path $local 'mysql-8.0.46-winx64\bin'
$logs=Join-Path $local 'logs'
$jdk=(Get-ChildItem -LiteralPath $local -Directory -Filter 'jdk-17*' | Select-Object -First 1).FullName
$jar=Join-Path $root 'backend\target\game-dialogue-system-1.0.0.jar'
$mysqlFlags=@('--no-defaults','--protocol=TCP','--host=127.0.0.1','--port=13306','--default-character-set=utf8mb4','--user=dialogue_app','--database=game_dialogue_db','--batch','--skip-column-names')

function Test-LocalListener([int]$port) {
    $tcp=New-Object Net.Sockets.TcpClient
    try { $tcp.Connect('127.0.0.1',$port); return $true } catch { return $false } finally { $tcp.Dispose() }
}
function Get-StackProcess([string]$name) {
    $file=Join-Path $local "$name.pid"
    if(!(Test-Path -LiteralPath $file)){return}
    $id=[int](Get-Content -LiteralPath $file -First 1)
    $proc=Get-CimInstance Win32_Process -Filter "ProcessId=$id"
    $expected=@{mysql="$local/my.ini";backend=$jar;frontend="$root/frontend/node_modules/vite/bin/vite.js"}[$name]
    if($proc -and $proc.CommandLine.Replace('\','/').Contains($expected.Replace('\','/'))){return $proc}
}
function Wait-Stack([string]$name,[int]$port) {
    for($i=0;$i -lt 120;$i++){
        if(Test-LocalListener $port){break}
        Start-Sleep -Milliseconds 500
    }
    if(!(Get-StackProcess $name) -or !(Test-LocalListener $port)){throw "$name did not start. See $logs"}
}
function Start-StackProcess([string]$name,[int]$port,[string]$program,[string[]]$arguments,[string]$cwd) {
    if(Get-StackProcess $name){ Wait-Stack $name $port;return }
    if(Test-LocalListener $port){throw "Port $port is already in use. No process was stopped."}
    $p=Start-Process -FilePath $program -ArgumentList $arguments -WorkingDirectory $cwd -PassThru -WindowStyle Hidden -RedirectStandardOutput "$logs\$name.log" -RedirectStandardError "$logs\$name-stderr.log"
    if($name -ne 'mysql'){Set-Content -Encoding Ascii -LiteralPath "$local\$name.pid" -Value $p.Id}
    Wait-Stack $name $port
}
function Stop-StackProcess([string]$name) {
    $p=Get-StackProcess $name
    if(!$p){return}
    if($name -eq 'mysql'){
        $env:MYSQL_PWD=(Import-Clixml "$local\admin.xml").GetNetworkCredential().Password
        try {
            & "$tools\mysqladmin.exe" --no-defaults --host=127.0.0.1 --port=13306 --user=root shutdown
            if($LASTEXITCODE){throw 'MySQL shutdown failed'}
        } finally { $env:MYSQL_PWD=$null }
    } else {
        Stop-Process -Id $p.ProcessId
    }
    if(Get-Process -Id $p.ProcessId -ErrorAction SilentlyContinue){Wait-Process -Id $p.ProcessId -Timeout 30 -ErrorAction SilentlyContinue}
}
function Build-Backend {
    $env:JAVA_HOME=$jdk
    & "$local\apache-maven-3.9.9\bin\mvn.cmd" -f "$root\backend\pom.xml" "-Dmaven.repo.local=$local\m2" -B -ntp package
    if($LASTEXITCODE){throw 'Maven package failed'}
}
if($Action -eq 'stop'){
    foreach($name in 'frontend','backend','mysql'){Stop-StackProcess $name}
    return
}
if($Action -eq 'status'){
    foreach($name in 'mysql','backend','frontend'){
        $p=Get-StackProcess $name
        if($p){Write-Output "$name $($p.ProcessId)"}else{Write-Output "$name stopped"}
    }
    return
}
if($Action -eq 'build'){
    Stop-StackProcess 'backend'
    Build-Backend
}
if($Action -eq 'restart-api'){Stop-StackProcess 'backend'}
if(!(Test-Path $jar)){Build-Backend}
Start-StackProcess 'mysql' 13306 "$tools\mysqld.exe" @("--defaults-file=$local/my.ini") $root
$app=Import-Clixml "$local\user.xml"
$env:MYSQL_PWD=$app.GetNetworkCredential().Password
try {
    & "$tools\mysql.exe" @mysqlFlags --execute="SELECT VERSION(),@@port,DATABASE(),COUNT(*) FROM sys_project;"
    if($LASTEXITCODE){throw 'Database verification failed'}
} finally { $env:MYSQL_PWD=$null }
$env:DB_USERNAME=$app.UserName
$env:DB_PASSWORD=$app.GetNetworkCredential().Password
$env:SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:13306/game_dialogue_db?characterEncoding=utf-8&serverTimezone=Asia/Shanghai&sslMode=REQUIRED'
try {
    Start-StackProcess 'backend' 8080 "$jdk\bin\java.exe" @('-Dfile.encoding=UTF-8','-jar',$jar,'--server.address=127.0.0.1','--server.port=8080') $root
} finally {
    $env:DB_PASSWORD=$null
    $env:DB_USERNAME=$null
    $env:SPRING_DATASOURCE_URL=$null
}
$env:VITE_USE_MOCK='false'
Start-StackProcess 'frontend' 5173 (Get-Command node.exe).Source @("$root/frontend/node_modules/vite/bin/vite.js",'--host','127.0.0.1','--port','5173','--strictPort') "$root\frontend"
$projects=Invoke-RestMethod -Uri 'http://127.0.0.1:5173/api/projects' -TimeoutSec 15
if($projects.code -ne 200){throw 'Failed to query projects through Vite'}
Write-Output "http://127.0.0.1:5173/  ($($projects.data.Count) projects)"
