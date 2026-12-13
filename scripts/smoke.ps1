$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8081/api'
$jar = Join-Path $env:TEMP 'yc-cookies.txt'
if (Test-Path $jar) { Remove-Item $jar -Force }

# PowerShell 5.1 mangles inline JSON quotes for native exe; write body to file instead.
function PostJson([string]$path, [string]$json) {
    $f = Join-Path $env:TEMP ('yc-body-' + [guid]::NewGuid().ToString('N') + '.json')
    [IO.File]::WriteAllText($f, $json, (New-Object Text.UTF8Encoding($false)))
    $out = & curl.exe -sS -b $jar -c $jar -X POST $path -H 'Content-Type: application/json' --data-binary "@$f"
    Remove-Item $f -Force
    return ($out -join '')
}

function GetJson([string]$path) {
    $out = & curl.exe -sS -b $jar -c $jar $path
    return ($out -join '')
}

Write-Host '--- login ---'
$login = PostJson "$base/auth/login" '{"username":"admin","password":"admin123"}'
$login

Write-Host '--- models ---'
GetJson "$base/catalog/models?capability=image"

Write-Host '--- create project ---'
$projJson = PostJson "$base/projects" '{"name":"smoke-project","ratio":"16:9","resolution":"720p"}'
$projJson
$proj = $projJson | ConvertFrom-Json

Write-Host '--- create node ---'
$nodeJson = PostJson "$base/projects/$($proj.publicId)/canvas/nodes" '{"type":"image"}'
$nodeJson
$node = $nodeJson | ConvertFrom-Json

Write-Host '--- price ---'
$priceBody = '{"projectId":"' + $proj.publicId + '","mediaType":"image","providerId":"provider_volc_ark","modelId":"doubao-seedream-5-0-flash-260915","size":"1K","ratio":"16:9"}'
PostJson "$base/catalog/price" $priceBody

Write-Host '--- submit ---'
$genBody = '{"nodeId":"' + $node.nodeId + '","mediaType":"image","providerId":"provider_volc_ark","modelId":"doubao-seedream-5-0-flash-260915","prompt":"autumn mountains golden forest morning mist","size":"1K","ratio":"16:9","confirmed":true}'
PostJson "$base/projects/$($proj.publicId)/generations" $genBody

Write-Host '--- wait 6s then list ---'
Start-Sleep -Seconds 6
GetJson "$base/generations?page=1&pageSize=5"

Write-Host '--- duplicate submit (expect 409 NODE_BUSY) ---'
$dupBody = '{"nodeId":"' + $node.nodeId + '","mediaType":"image","providerId":"provider_volc_ark","modelId":"doubao-seedream-5-0-flash-260915","prompt":"dup","size":"1K","ratio":"16:9","confirmed":true}'
$f = Join-Path $env:TEMP 'yc-dup.json'
[IO.File]::WriteAllText($f, $dupBody, (New-Object Text.UTF8Encoding($false)))
$code = & curl.exe -sS -o "$env:TEMP\yc-dup-resp.json" -w '%{http_code}' -b $jar -X POST "$base/projects/$($proj.publicId)/generations" -H 'Content-Type: application/json' --data-binary "@$f"
Write-Host "HTTP $code"
Get-Content "$env:TEMP\yc-dup-resp.json" -Raw

Write-Host '--- points ---'
GetJson "$base/points/profile"

Write-Host '--- my usage ---'
GetJson "$base/usage/me"

Write-Host '--- admin users ---'
GetJson "$base/admin/users"

Write-Host '--- admin usage ---'
GetJson "$base/admin/usage"
