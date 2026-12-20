param([string]$StateDir = $env:SHOP_DOCKER_STATE_DIR)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding
if (-not $StateDir) {
    # Data only: UTF-8 default relative state path. Keep this script ASCII-compatible for Windows PowerShell 5.
    $defaultRelativePath = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('Li4vLi4vLi4vZG9jcy/mlofmoaMvc2hpd3VzaG9wL+WNj+S9nOadkOaWmS/lvIDlj5Ev5pys5ZywRG9ja2Vy546v5aKDLzIwMjYxMTA5LTAxL3J1bnRpbWU='))
    $StateDir = Join-Path $PSScriptRoot $defaultRelativePath
}
$StateDir = [IO.Path]::GetFullPath($StateDir)
[IO.Directory]::CreateDirectory($StateDir) | Out-Null
$envFile = Join-Path $StateDir 'docker-local.env'
$runtimeFile = Join-Path $StateDir 'application-local.yml'
$utf8 = New-Object Text.UTF8Encoding($false)
function New-LocalSecret([switch]$Base64) {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    if ($Base64) { return [Convert]::ToBase64String($bytes) }
    return ([BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant()
}
if (-not (Test-Path -LiteralPath $envFile)) {
    $existingVolume = & docker volume ls --filter 'name=^shiwushop-local_mysql-data$' --format '{{.Name}}'
    if ($LASTEXITCODE -ne 0) { throw 'Cannot check Docker volume ownership; no new keys were generated.' }
    if ($existingVolume -eq 'shiwushop-local_mysql-data') {
        throw 'Existing MySQL volume but local credentials/keys are missing. Restore the original docker-local.env; never regenerate keys or delete the volume.'
    }
    $lines = @(
        '# Generated local-development credentials; do not commit or reuse for production.'
        ('SHOP_DOCKER_MYSQL_PASSWORD=' + (New-LocalSecret))
        ('SHOP_DOCKER_MYSQL_ROOT_PASSWORD=' + (New-LocalSecret))
        ('SHOP_DOCKER_PRIVACY_KEY=' + (New-LocalSecret -Base64))
        ('SHOP_DOCKER_SMS_LOOKUP_KEY=' + (New-LocalSecret -Base64))
        ('SHOP_DOCKER_CURSOR_SECRET=' + (New-LocalSecret -Base64))
    )
    [IO.File]::WriteAllLines($envFile, $lines, $utf8)
}
$secrets = @{}
foreach ($line in [IO.File]::ReadAllLines($envFile)) {
    if ($line -match '^(SHOP_DOCKER_[A-Z_]+)=(.+)$') { $secrets[$Matches[1]] = $Matches[2] }
}
foreach ($key in @('SHOP_DOCKER_MYSQL_PASSWORD','SHOP_DOCKER_MYSQL_ROOT_PASSWORD','SHOP_DOCKER_PRIVACY_KEY','SHOP_DOCKER_SMS_LOOKUP_KEY','SHOP_DOCKER_CURSOR_SECRET')) {
    if (-not $secrets[$key]) { throw "Missing generated local setting: $key; do not regenerate keys for an existing volume." }
    # Compose process variables outrank --env-file; make both use the same generated values.
    [Environment]::SetEnvironmentVariable($key, $secrets[$key], 'Process')
}
$stateYaml = $StateDir.Replace('\','/')
# Override the default optional local-data import via the launcher's explicit spring.config.import.
# Never persist rocket-preflight-verified=true: only the successful current launch may supply it.
$runtime = @"
spring:
  datasource:
    password: '$($secrets['SHOP_DOCKER_MYSQL_PASSWORD'])'
logging:
  file:
    name: '$stateYaml/logs/shiwushop.log'
shop:
  account:
    deletion-request-enabled: true
  marketing:
    enabled: true
  member:
    enabled: true
    reward-start-at: '2026-01-13T12:00:00'
  privacy:
    key-v1-base64: '$($secrets['SHOP_DOCKER_PRIVACY_KEY'])'
  sms:
    lookup-key-base64: '$($secrets['SHOP_DOCKER_SMS_LOOKUP_KEY'])'
  search:
    cursor-secret: '$($secrets['SHOP_DOCKER_CURSOR_SECRET'])'
  media:
    root: '$stateYaml/media'
  payment:
    bill-root: '$stateYaml/payment-bills'
"@
[IO.File]::WriteAllText($runtimeFile, $runtime, $utf8)
$compose = Join-Path $PSScriptRoot 'compose.yml'
$dockerArgs = @('compose','-p','shiwushop-local','--env-file',$envFile,'-f',$compose)
& docker @dockerArgs up -d --wait --wait-timeout 240 mysql redis namesrv broker
if ($LASTEXITCODE -ne 0) { throw 'Local Docker startup failed. Inspect this compose project only; do not delete volumes.' }
function Invoke-RocketAdmin {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $output = & docker @dockerArgs exec -T -e 'JAVA_OPT_EXT=-Xms64m -Xmx128m' broker sh /opt/rocketmq/bin/mqadmin @args 2>&1
    $adminExit = $LASTEXITCODE
    $ErrorActionPreference = $previous
    if ($adminExit -ne 0 -or ($output -join "`n") -match 'SubCommandException') { throw "RocketMQ preflight failed: $($args[0])`n$($output -join "`n")" }
    return $output
}
Invoke-RocketAdmin clusterList -n namesrv:9876 | Write-Output
$effective = Invoke-RocketAdmin getBrokerConfig -n namesrv:9876 -b broker:29911
$configuration = $effective -join [Environment]::NewLine
if ($configuration -notmatch '(?m)^timerWheelEnable\s*=\s*true\s*$' -or
    $configuration -notmatch '(?m)^timerMaxDelaySec\s*=\s*(\d+)\s*$' -or [long]$Matches[1] -lt 259200) {
    throw 'Broker must enable timerWheelEnable and timerMaxDelaySec >= 259200.'
}
Invoke-RocketAdmin updateTopic -n namesrv:9876 -b broker:29911 -t shiwushop-shipment-auto-confirm -r 2 -w 2 -a '+message.type=DELAY' | Write-Output
Invoke-RocketAdmin updateSubGroup -n namesrv:9876 -b broker:29911 -g shiwushop-shipment-auto-confirm -r 15 | Write-Output
Write-Output 'ROCKET_PREFLIGHT_OK timerWheelEnable=true timerMaxDelaySec>=259200'
# Machine-readable handoff to LocalShiwushopApplication. This line contains a path, never a secret.
Write-Output ('SHIWUSHOP_RUNTIME_CONFIG=' + $runtimeFile)
