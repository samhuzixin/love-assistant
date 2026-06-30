$ErrorActionPreference = 'Stop'

$urls = @(
    'https://www.codefather.cn/course/1915010091721236482/section/1915011053345120257',
    'https://www.codefather.cn/course/1915010091721236482/section/1915011190993788930',
    'https://www.codefather.cn/course/1915010091721236482/section/1915011476122574850',
    'https://www.codefather.cn/course/1915010091721236482/section/1915368728483672065',
    'https://www.codefather.cn/course/1915010091721236482/section/1916676331948027906',
    'https://www.codefather.cn/course/1915010091721236482/section/1916804058325704706',
    'https://www.codefather.cn/course/1915010091721236482/section/1920435766373552129',
    'https://www.codefather.cn/course/1915010091721236482/section/1920794055716278274',
    'https://www.codefather.cn/course/1915010091721236482/section/1923324591245287425',
    'https://www.codefather.cn/course/1915010091721236482/section/1924791167446343681',
    'https://www.codefather.cn/course/1915010091721236482/section/1925506761184067586',
    'https://www.codefather.cn/course/1915010091721236482/section/1938143940370300930',
    'https://www.codefather.cn/course/1915010091721236482/section/1915011370557452289'
)

$outDir = Join-Path (Get-Location) 'docs\codefather-captures'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$script:cdpId = 0

function New-CdpClient([string]$WebSocketUrl) {
    $client = [System.Net.WebSockets.ClientWebSocket]::new()
    [void]$client.ConnectAsync([Uri]$WebSocketUrl, [Threading.CancellationToken]::None).GetAwaiter().GetResult()
    return $client
}

function Send-Cdp($Client, [string]$Method, $Params = @{}) {
    $script:cdpId++
    $message = @{
        id = $script:cdpId
        method = $Method
        params = $Params
    } | ConvertTo-Json -Depth 30 -Compress

    $bytes = [Text.Encoding]::UTF8.GetBytes($message)
    $Client.SendAsync(
        [ArraySegment[byte]]::new($bytes),
        [System.Net.WebSockets.WebSocketMessageType]::Text,
        $true,
        [Threading.CancellationToken]::None
    ).GetAwaiter().GetResult()

    $buffer = New-Object byte[] 1048576
    while ($true) {
        $stream = [System.IO.MemoryStream]::new()
        do {
            $result = $Client.ReceiveAsync(
                [ArraySegment[byte]]::new($buffer),
                [Threading.CancellationToken]::None
            ).GetAwaiter().GetResult()
            if ($result.Count -gt 0) {
                $stream.Write($buffer, 0, $result.Count)
            }
        } while (-not $result.EndOfMessage)

        $text = [Text.Encoding]::UTF8.GetString($stream.ToArray())
        if ([string]::IsNullOrWhiteSpace($text)) {
            continue
        }

        $response = $text | ConvertFrom-Json
        if ($response.id -eq $script:cdpId) {
            return $response
        }
    }
}

function Get-SectionId([string]$Url) {
    if ($Url -match '/section/(\d+)') {
        return $Matches[1]
    }
    return [Guid]::NewGuid().ToString('N')
}

function New-MarkdownSafeLine([string]$Line) {
    $value = ($Line -replace '\s+', ' ').Trim()
    if ($value.Length -gt 180) {
        $value = $value.Substring(0, 180) + '...'
    }
    return $value
}

$target = Invoke-RestMethod -Method Put -Uri 'http://127.0.0.1:9222/json/new?about:blank'
$client = New-CdpClient $target.webSocketDebuggerUrl

Send-Cdp $client 'Page.enable' | Out-Null
Send-Cdp $client 'Runtime.enable' | Out-Null

$items = @()
$index = 0

foreach ($url in $urls) {
    $index++
    Write-Host "Collecting $index/$($urls.Count): $url"

    Send-Cdp $client 'Page.navigate' @{ url = $url } | Out-Null
    Send-Cdp $client 'Page.bringToFront' | Out-Null

    $pageReady = $false
    for ($wait = 0; $wait -lt 30; $wait++) {
        Start-Sleep -Seconds 1
        $state = Send-Cdp $client 'Runtime.evaluate' @{
            expression = '({ href: location.href, ready: document.readyState, len: document.body ? document.body.innerText.length : 0 })'
            returnByValue = $true
        }
        $stateValue = $state.result.result.value
        if (($stateValue.href -like '*codefather.cn/course/*') -and ($stateValue.len -gt 800)) {
            $pageReady = $true
            break
        }
    }

    Send-Cdp $client 'Runtime.evaluate' @{
        expression = 'window.scrollTo(0,0); void 0'
        returnByValue = $true
    } | Out-Null
    Start-Sleep -Seconds 2

    $sectionId = Get-SectionId $url
    $screenshot = Send-Cdp $client 'Page.captureScreenshot' @{
        format = 'png'
        fromSurface = $true
    }
    $pngPath = Join-Path $outDir ("{0:D2}-{1}.png" -f $index, $sectionId)
    [IO.File]::WriteAllBytes($pngPath, [Convert]::FromBase64String($screenshot.result.data))

    $ocrBase = Join-Path $outDir ("{0:D2}-{1}-ocr" -f $index, $sectionId)
    & tesseract --tessdata-dir 'tools\tessdata' $pngPath $ocrBase -l chi_sim+eng --psm 6 2>$null | Out-Null
    $ocrPath = $ocrBase + '.txt'
    $ocrText = ''
    if (Test-Path $ocrPath) {
        $ocrText = Get-Content -Path $ocrPath -Raw -Encoding UTF8
    }

    $extractExpression = @'
(() => {
  const clean = s => (s || '').replace(/[\t\u00a0]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim();
  const title = document.title || '';
  const heading = Array.from(document.querySelectorAll('h1,h2,h3')).map(e => e.innerText.trim()).find(Boolean) || '';
  const all = clean(document.body ? document.body.innerText : '');
  const lines = all.split('\n').map(s => s.trim()).filter(Boolean);
  const noise = [
    /^Google Chrome/, /^http:\/\/|^https:\/\//, /^Cursor$/, /^Codex$/, /^Ask Gemini/i,
    /^Home$/, /^File$/, /^Edit$/, /^View$/, /^Window$/, /^Help$/, /^Show more$/i
  ];
  const filtered = [];
  for (const line of lines) {
    if (noise.some(r => r.test(line))) continue;
    filtered.push(line);
  }
  return { title, heading, url: location.href, text: filtered.join('\n') };
})()
'@

    $extracted = Send-Cdp $client 'Runtime.evaluate' @{
        expression = $extractExpression
        returnByValue = $true
        awaitPromise = $true
    }
    $value = $extracted.result.result.value

    $items += [pscustomobject]@{
        index = $index
        sectionId = $sectionId
        url = $url
        actualUrl = $value.url
        title = $value.title
        heading = $value.heading
        text = $value.text
        ocrText = $ocrText
        screenshot = $pngPath
        ocrFile = $ocrPath
        pageReady = $pageReady
    }
}

try {
    [void]$client.CloseAsync(
        [System.Net.WebSockets.WebSocketCloseStatus]::NormalClosure,
        'done',
        [Threading.CancellationToken]::None
    ).GetAwaiter().GetResult()
}
catch {
    Write-Host ('CDP close skipped: ' + $_.Exception.Message)
}

$rawJson = Join-Path $outDir 'extracted-sections.json'
$items | ConvertTo-Json -Depth 8 | Set-Content -Path $rawJson -Encoding UTF8

$md = [System.Text.StringBuilder]::new()
[void]$md.AppendLine('# CodeFather Spring AI + RAG + MCP Course Notes')
[void]$md.AppendLine('')
[void]$md.AppendLine('> Built from logged-in Chrome page screenshots plus visible page text extraction. This file is a project-study summary, not a full reproduction of course text.')
[void]$md.AppendLine('')
[void]$md.AppendLine('## Collection')
[void]$md.AppendLine('')
[void]$md.AppendLine(('- Collected at: ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss')))
[void]$md.AppendLine('- Screenshots: `docs/codefather-captures/`')
[void]$md.AppendLine('- Raw extracted text: `docs/codefather-captures/extracted-sections.json`')
[void]$md.AppendLine('')
[void]$md.AppendLine('## Section Notes')

foreach ($item in $items) {
    $name = $item.heading
    if ([string]::IsNullOrWhiteSpace($name)) {
        $name = $item.title
    }
    if ([string]::IsNullOrWhiteSpace($name)) {
        $name = 'Section ' + $item.sectionId
    }

    $lines = @($item.text -split "`n" | Where-Object { $_.Trim().Length -gt 0 })
    $contentLines = @($lines | Where-Object { $_ -notmatch '^https?://' } | Select-Object -First 55)

    [void]$md.AppendLine('')
    [void]$md.AppendLine(('### ' + $item.index + '. ' + $name))
    [void]$md.AppendLine('')
    [void]$md.AppendLine(('- Link: ' + $item.url))
    [void]$md.AppendLine(('- Screenshot: `docs/codefather-captures/' + (Split-Path $item.screenshot -Leaf) + '`'))
    [void]$md.AppendLine(('- OCR text file: `docs/codefather-captures/' + (Split-Path $item.ocrFile -Leaf) + '`'))
    [void]$md.AppendLine('')
    [void]$md.AppendLine('**Visible content highlights**')
    [void]$md.AppendLine('')

    $ocrLines = @()
    if (-not [string]::IsNullOrWhiteSpace($item.ocrText)) {
        $ocrLines = @($item.ocrText -split "`n" | Where-Object { $_.Trim().Length -gt 0 } | Select-Object -First 25)
    }
    $mergedLines = @($ocrLines + $contentLines)

    $seen = [System.Collections.Generic.HashSet[string]]::new()
    $count = 0
    foreach ($line in $mergedLines) {
        $trimmed = New-MarkdownSafeLine $line
        if ($trimmed.Length -lt 2) {
            continue
        }
        if ($seen.Add($trimmed)) {
            [void]$md.AppendLine(('- ' + $trimmed))
            $count++
        }
        if ($count -ge 24) {
            break
        }
    }
    if ($count -eq 0) {
        [void]$md.AppendLine('- No useful visible text was extracted. The page may not have loaded or access may be restricted.')
    }
}

[void]$md.AppendLine('')
[void]$md.AppendLine('## Project Summary')
[void]$md.AppendLine('')
[void]$md.AppendLine('- The course path focuses on building an AI assistant with Spring AI, model access, RAG, tool calling, MCP, and agent-style orchestration.')
[void]$md.AppendLine('- Backend engineering focus areas include ChatClient, Advisors, ChatMemory, VectorStore, ToolCallback, MCP Client, persistence, and API service exposure.')
[void]$md.AppendLine('- The local project already contains chat, RAG, custom tools, MCP configuration, PGVector, PostgreSQL chat memory, and DashScope integration.')
[void]$md.AppendLine('- Current hardening work should focus on profile-specific MCP configuration, UTF-8 source consistency, secret management, and test isolation.')

$outMd = Join-Path (Get-Location) 'docs\codefather-course-notes.md'
[IO.File]::WriteAllText($outMd, $md.ToString(), [Text.Encoding]::UTF8)

Write-Host "DONE $outMd"
Write-Host "RAW $rawJson"
