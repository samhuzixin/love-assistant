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

    $buffer = New-Object byte[] 2097152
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

function New-SafeLine([string]$Line) {
    $value = ($Line -replace '\s+', ' ').Trim()
    if ($value.Length -gt 140) {
        $value = $value.Substring(0, 140) + '...'
    }
    return $value
}

$items = @()
$index = 0

$extractExpression = @'
(() => {
  const normalize = s => (s || '')
    .replace(/[\u200b-\u200f\u202a-\u202e\u2060-\u206f\ufeff]/g, '')
    .replace(/[\t\u00a0]+/g, ' ')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
  const title = document.title || '';
  const text = normalize(document.body ? document.body.innerText : '');
  const lines = text.split('\n').map(s => normalize(s)).filter(Boolean);
  const noise = [
    /^编程导航教程$/, /^首页$/, /^文字教程$/, /^视频教程$/, /^Accessibility guide/,
    /^Navigate the tree/, /^enter to execute/, /^f2 to start/, /^escape to abort/,
    /^control\+shift\+d/, /^SpringAI \+ RAG \+ MCP 全栈/, /^阅读\s*\d/,
    /^作者：/, /^登 录$/, /^登录$/, /^♻️ 已废弃$/
  ];
  const filtered = lines.filter(line => !noise.some(r => r.test(line)));
  const headings = filtered.filter(line =>
    /^(一|二|三|四|五|六|七|八|九|十)、/.test(line) ||
    /^第\s*\d+\s*期/.test(line) ||
    /^\d+\s*[-、.]/.test(line) ||
    /本节重点|项目介绍|项目优势|功能梳理|技术选型|架构设计|准备工作|Prompt|RAG|MCP|工具调用|智能体|服务化|简历|面试/.test(line)
  ).slice(0, 40);
  const content = filtered.filter(line =>
    line.length >= 4 &&
    !/^AI 超级智能体项目(介绍|大纲|源码|文字教程|简历写法|面试题解)$/.test(line)
  ).slice(0, 80);
  return {
    href: location.href,
    title,
    len: text.length,
    hasLogin: text.includes('登 录') || text.includes('登录'),
    headings,
    content
  };
})()
'@

foreach ($url in $urls) {
    $index++
    Write-Host "DOM collecting $index/$($urls.Count): $url"

    $client = $null
    $target = $null
    $value = $null
    try {
        $target = Invoke-RestMethod -Method Put -Uri 'http://127.0.0.1:9222/json/new?about:blank'
        $client = New-CdpClient $target.webSocketDebuggerUrl
        Send-Cdp $client 'Page.enable' | Out-Null
        Send-Cdp $client 'Runtime.enable' | Out-Null
        Send-Cdp $client 'Page.navigate' @{ url = $url } | Out-Null
        Send-Cdp $client 'Page.bringToFront' | Out-Null

        for ($wait = 0; $wait -lt 25; $wait++) {
            Start-Sleep -Seconds 1
            $result = Send-Cdp $client 'Runtime.evaluate' @{
                expression = $extractExpression
                returnByValue = $true
                awaitPromise = $true
            }
            $value = $result.result.result.value
            if (($value.href -like '*codefather.cn/course/*') -and ($value.len -gt 500)) {
                break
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
    }
    catch {
        Write-Host ('Collect failed: ' + $_.Exception.Message)
        if ($client -ne $null) {
            try {
                [void]$client.Abort()
            }
            catch {}
        }
    }

    if ($value -eq $null) {
        $value = [pscustomobject]@{
            href = $url
            title = ''
            len = 0
            hasLogin = $false
            headings = @()
            content = @()
        }
    }

    $items += [pscustomobject]@{
        index = $index
        url = $url
        actualUrl = $value.href
        title = $value.title
        length = $value.len
        hasLoginText = $value.hasLogin
        headings = @($value.headings)
        content = @($value.content)
    }
}

$outDir = Join-Path (Get-Location) 'docs\codefather-dom'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$metaPath = Join-Path $outDir 'section-metadata.json'
$items | ConvertTo-Json -Depth 8 | Set-Content -Path $metaPath -Encoding UTF8

$md = [System.Text.StringBuilder]::new()
[void]$md.AppendLine('# CodeFather Course DOM Notes')
[void]$md.AppendLine('')
[void]$md.AppendLine('> Built from Chrome DOM text extraction because the page blocks screenshots. This is a concise study summary, not a full reproduction of course text.')
[void]$md.AppendLine('')
[void]$md.AppendLine('## Collection')
[void]$md.AppendLine('')
[void]$md.AppendLine(('- Collected at: ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss')))
[void]$md.AppendLine('- Source metadata: `docs/codefather-dom/section-metadata.json`')
[void]$md.AppendLine('- Method: Chrome DevTools Protocol `document.body.innerText`, cleaned and summarized.')
[void]$md.AppendLine('')
[void]$md.AppendLine('## Section Summaries')

foreach ($item in $items) {
    $title = $item.title
    if ($title -match '^(.*?) - SpringAI') {
        $title = $Matches[1]
    }
    if ([string]::IsNullOrWhiteSpace($title)) {
        $title = 'Section ' + $item.index
    }

    [void]$md.AppendLine('')
    [void]$md.AppendLine(('### ' + $item.index + '. ' + $title))
    [void]$md.AppendLine('')
    [void]$md.AppendLine(('- Link: ' + $item.url))
    [void]$md.AppendLine(('- Extracted text length: ' + $item.length))
    [void]$md.AppendLine('')

    $headings = @($item.headings | Select-Object -First 12)
    if ($headings.Count -gt 0) {
        [void]$md.AppendLine('Key headings:')
        foreach ($heading in $headings) {
            [void]$md.AppendLine(('- ' + (New-SafeLine $heading)))
        }
        [void]$md.AppendLine('')
    }

    $content = @($item.content | Select-Object -First 10)
    if ($content.Count -gt 0) {
        [void]$md.AppendLine('Notes:')
        foreach ($line in $content) {
            [void]$md.AppendLine(('- ' + (New-SafeLine $line)))
        }
    }
    else {
        [void]$md.AppendLine('Notes:')
        [void]$md.AppendLine('- No useful page text was available. Re-open this section in a logged-in debug Chrome session and collect again.')
    }
}

[void]$md.AppendLine('')
[void]$md.AppendLine('## Engineering Takeaways For This Repository')
[void]$md.AppendLine('')
[void]$md.AppendLine('- Organize the project docs around model access, AI app development, RAG, tool calling, MCP, agent design, and service deployment.')
[void]$md.AppendLine('- Map course concepts to local code: `LoveApp`, `PgsqlChatMemory`, `LoveAppRagCustomAdvisorFactory`, `ToolRegistration`, and MCP configuration files.')
[void]$md.AppendLine('- Keep generated notes concise. Avoid storing full course text in the repository; use summaries and implementation checklists instead.')
[void]$md.AppendLine('- Screenshot/OCR is unreliable on this site due to anti-screenshot behavior; DOM extraction is the practical route.')

$outMd = Join-Path (Get-Location) 'docs\codefather-dom-notes.md'
[IO.File]::WriteAllText($outMd, $md.ToString(), [Text.Encoding]::UTF8)

Write-Host "DONE $outMd"
Write-Host "META $metaPath"
