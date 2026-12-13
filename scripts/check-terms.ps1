# 术语检查：前端文案与注释中不得出现禁用词（规则见 docs/glossary.md）。
# 用法：pwsh ./scripts/check-terms.ps1
# 豁免：在违规行或它的上一行写 term-ok 注释（<!-- term-ok --> 或 // term-ok）。
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$src = [IO.Path]::Combine($root, 'frontend', 'src')
if (-not (Test-Path $src)) { throw "missing frontend source: $src" }

# 禁用词（扫描范围：frontend/src 下的 .vue / .ts）
$bannedWords = @('卡片')

# 自检：脚本若被以非 UTF-8 方式保存，中文字面量会损坏；这里直接报错，避免静默放行
if ($bannedWords[0].Length -ne 2 -or [int][char]$bannedWords[0][0] -ne 0x5361 -or [int][char]$bannedWords[0][1] -ne 0x7247) {
    throw 'check-terms.ps1 must be saved as UTF-8 with BOM'
}

$files = @(Get-ChildItem -Path $src -Recurse -File |
    Where-Object { $_.Extension -eq '.vue' -or $_.Extension -eq '.ts' } |
    Sort-Object FullName)

$violations = New-Object System.Collections.Generic.List[string]
$utf8 = New-Object System.Text.UTF8Encoding($false)

foreach ($file in $files) {
    $lines = [IO.File]::ReadAllLines($file.FullName, $utf8)
    for ($i = 0; $i -lt $lines.Length; $i++) {
        $line = $lines[$i]
        $exempt = $line.Contains('term-ok') -or ($i -gt 0 -and $lines[$i - 1].Contains('term-ok'))
        if ($exempt) { continue }

        foreach ($word in $bannedWords) {
            if ($line.Contains($word)) {
                $relative = $file.FullName.Substring($root.Length + 1).Replace('\', '/')
                $violations.Add("${relative}:$($i + 1): 禁用词「$word」，请改用领域词（卡片 → 节点）")
                break
            }
        }
    }
}

if ($violations.Count -gt 0) {
    Write-Host 'term check violations:'
    foreach ($v in $violations) { Write-Host "  - $v" }
    Write-Host "term check: $($files.Count) files, $($violations.Count) violations"
    exit 1
}

Write-Host "term check: $($files.Count) files, 0 violations"
exit 0
