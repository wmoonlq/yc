$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8081/api'
$jar = Join-Path $env:TEMP 'yc-cookies2.txt'
if (Test-Path $jar) { Remove-Item $jar -Force }
[IO.File]::WriteAllText("$env:TEMP\yc-login.json", '{"username":"admin","password":"admin123"}', (New-Object Text.UTF8Encoding($false)))

function PostJson([string]$path, [string]$json) {
    $f = Join-Path $env:TEMP ('yc-b-' + [guid]::NewGuid().ToString('N') + '.json')
    [IO.File]::WriteAllText($f, $json, (New-Object Text.UTF8Encoding($false)))
    $out = & curl.exe -sS -b $jar -c $jar -X POST $path -H 'Content-Type: application/json' --data-binary "@$f"
    Remove-Item $f -Force
    return ($out -join '')
}

function PostRaw([string]$path, [string]$json) {
    $f = Join-Path $env:TEMP ('yc-b-' + [guid]::NewGuid().ToString('N') + '.json')
    [IO.File]::WriteAllText($f, $json, (New-Object Text.UTF8Encoding($false)))
    $code = & curl.exe -sS -o "$env:TEMP\yc-out.json" -w '%{http_code}' -b $jar -X POST $path -H 'Content-Type: application/json' --data-binary "@$f"
    Remove-Item $f -Force
    return @{ code = $code; body = (Get-Content "$env:TEMP\yc-out.json" -Raw) }
}

& curl.exe -sS -c $jar -X POST "$base/auth/login" -H 'Content-Type: application/json' -d "@$env:TEMP\yc-login.json" | Out-Null

$proj = (PostJson "$base/projects" '{"name":"invariant-check","ratio":"16:9","resolution":"720p"}') | ConvertFrom-Json
$vid = (PostJson "$base/projects/$($proj.publicId)/canvas/nodes" '{"type":"video"}') | ConvertFrom-Json
Write-Host ("video node: " + $vid.nodeId)

Write-Host '--- video duration=7 without confirmation (expect 400 DURATION_NOT_ALLOWED) ---'
$bad = '{"nodeId":"' + $vid.nodeId + '","mediaType":"video","providerId":"provider_f3cde494d02f44d85f9c49249f0c9669","modelId":"seedance-2-0-mini","prompt":"slow push in","resolution":"480p","ratio":"16:9","duration":7,"mode":"text","confirmed":true,"confirmedDuration":false}'
$r1 = PostRaw "$base/projects/$($proj.publicId)/generations" $bad
Write-Host ("HTTP " + $r1.code)
$r1.body

Write-Host '--- resubmit with confirmedDuration=true (expect 202) ---'
$ok = '{"nodeId":"' + $vid.nodeId + '","mediaType":"video","providerId":"provider_f3cde494d02f44d85f9c49249f0c9669","modelId":"seedance-2-0-mini","prompt":"slow push in","resolution":"480p","ratio":"16:9","duration":8,"mode":"text","confirmed":true,"confirmedDuration":true}'
$r2 = PostRaw "$base/projects/$($proj.publicId)/generations" $ok
Write-Host ("HTTP " + $r2.code)
$r2.body

Write-Host '--- immediate duplicate on same node (expect 409 NODE_BUSY) ---'
$r3 = PostRaw "$base/projects/$($proj.publicId)/generations" $ok
Write-Host ("HTTP " + $r3.code)
$r3.body
