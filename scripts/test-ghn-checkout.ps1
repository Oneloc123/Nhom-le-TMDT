# Read-only GHN diagnosis: shop listing, address catalogue, preview (never create).
# Run from Windows PowerShell 5.1 or PowerShell 7. Credentials stay on this machine.
param(
    [ValidateSet('staging','production')][string]$Environment,
    [string]$Province = 'Thành phố Hồ Chí Minh',
    [string]$Ward = 'Phường Linh Xuân'
)
$ErrorActionPreference = 'Stop'
# Decode GHN response bytes as UTF-8 independently of the console code page.
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
function EnvValue($name) { ([string][Environment]::GetEnvironmentVariable($name)).Trim() }
$token = EnvValue 'GHN_CHECKOUT_TOKEN'
$shop = EnvValue 'GHN_CHECKOUT_SHOP_ID'
$scopedEnv = EnvValue 'GHN_CHECKOUT_ENV'
# Checkout must never use GHN_TOKEN / GHN_SHOP_ID (tracking account).
if (([bool]$token) -ne ([bool]$shop)) {
    throw 'Incomplete GHN_CHECKOUT_TOKEN / GHN_CHECKOUT_SHOP_ID pair. Set both or clear both to enter them locally.'
}
if (-not $token) {
    $secure = Read-Host 'GHN CHECKOUT API token (hidden; local only)' -AsSecureString
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try { $token = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr).Trim() }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}
if (-not $shop) { $shop = (Read-Host 'GHN CHECKOUT Shop ID matching this token').Trim() }
if (-not $Environment) {
    $resolvedEnvironment = $scopedEnv
    if (-not $resolvedEnvironment) { $resolvedEnvironment = EnvValue 'GHN_ENV' }
    if (-not $resolvedEnvironment) { $resolvedEnvironment = 'staging' }
    if ($resolvedEnvironment -notin @('staging','production')) {
        throw 'GHN_CHECKOUT_ENV or GHN_ENV must be staging or production.'
    }
    $Environment = $resolvedEnvironment.ToLowerInvariant()
}
if (-not $token -or $shop -notmatch '^[1-9][0-9]*$' -or $Environment -notin @('staging','production')) {
    throw 'Invalid checkout configuration.'
}
$gateway = if ($Environment -eq 'production') { 'https://online-gateway.ghn.vn' } else { 'https://dev-online-gateway.ghn.vn' }
$phone = (Read-Host 'Valid recipient phone for preview only (10 digits)').Trim()
if ($phone -notmatch '^0[0-9]{9}$') { throw 'Expected a 10-digit phone number.' }
$address = (Read-Host 'Detailed delivery address for preview only').Trim()
if (-not $address) { throw 'Address required.' }
$headers = @{Token=$token; ShopId=$shop}
function SafeMessage([string]$message) {
    if ($token) { $message = $message.Replace($token,'[TOKEN REDACTED]') }
    if ($phone) { $message = $message.Replace($phone,'[PHONE REDACTED]') }
    if ($address) { $message = $message.Replace($address,'[ADDRESS REDACTED]') }
    return $message
}
function Call-Ghn($step,$uri,$method='GET',$body=$null,$requestHeaders=$headers) {
    Write-Host ""
    Write-Host "[$step]" -ForegroundColor Cyan
    $args = @{Uri=$uri;Method=$method;Headers=$requestHeaders;TimeoutSec=20;UseBasicParsing=$true;ErrorAction='Stop'}
    if ($null -ne $body) {
        $args.ContentType = 'application/json; charset=utf-8'
        $args.Body = [Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Depth 8 -Compress))
    }
    try {
        $response = Invoke-WebRequest @args
    } catch {
        $status = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { 'network' }
        $raw = $_.ErrorDetails.Message
        if (-not $raw -and $_.Exception.Response -is [System.Net.HttpWebResponse]) {
            $reader = New-Object IO.StreamReader($_.Exception.Response.GetResponseStream())
            try { $raw = $reader.ReadToEnd() } finally { $reader.Dispose() }
        }
        Write-Host "HTTP: $status" -ForegroundColor Red
        try {
            $err = $raw | ConvertFrom-Json -ErrorAction Stop
            Write-Host "code_message: $(SafeMessage ([string]$err.code_message))"
            Write-Host "message: $(SafeMessage ([string]$err.message))"
        } catch { Write-Host 'No readable GHN JSON error body.' }
        return $null
    }
    if ($response.RawContentStream -and $response.RawContentStream.CanSeek) {
        $response.RawContentStream.Position = 0
        $reader = New-Object System.IO.StreamReader($response.RawContentStream, [Text.Encoding]::UTF8, $true, 1024, $true)
        try { $json = $reader.ReadToEnd() } finally { $reader.Dispose() }
    } else {
        $json = $response.Content
    }
    $result = $json | ConvertFrom-Json
    Write-Host "HTTP: $($response.StatusCode); API code: $($result.code)"
    if ($result.code -ne 200) {
        Write-Host "code_message: $(SafeMessage ([string]$result.code_message))"
        Write-Host "message: $(SafeMessage ([string]$result.message))"
        return $null
    }
    return $result.data
}
function NameKey([string]$value) {
    $value = $value.ToLowerInvariant().Replace('đ','d').Normalize([Text.NormalizationForm]::FormD)
    $value = $value -replace '\p{M}+','' -replace '[^a-z0-9]+',' '
    return ($value.Trim() -replace '^(thanh pho|tp|tinh|phuong|p|xa|thi tran)\s+','').Trim()
}
function MatchName($rows,[string]$name) {
    $key = NameKey $name
    $matchesFound = @($rows | Where-Object {
        $_.status -eq 1 -and ((NameKey $_.name) -eq $key -or @($_.extension_names | Where-Object { (NameKey $_) -eq $key }).Count -gt 0)
    })
    if ($matchesFound.Count -ne 1) { throw "GHN address match count: $($matchesFound.Count) for $name" }
    return $matchesFound[0]
}
Write-Host "Environment: $Environment; Shop ID: $shop; token configured (hidden)"
$shops = Call-Ghn '1 SHOP LIST' "$gateway/shiip/public-api/v2/shop/all?offset=0&limit=100" 'GET' $null @{Token=$token}
if ($null -eq $shops) { return }
$selected = @($shops.shops | Where-Object { [string]$_._id -eq $shop })
if ($selected.Count -eq 0) { Write-Host 'Checkout Shop ID not found in first 100 shops for this token; verify environment, account or pagination. Stopping diagnosis.' -ForegroundColor Red; return }
else { Write-Host "Shop matched. Status=$($selected[0].status); pickup district ID=$($selected[0].district_id); pickup ward configured=$([bool]$selected[0].ward_code)" }
$provinces = Call-Ghn '2 PROVINCE CATALOG' "$gateway/shiip/public-api/v3/master-data/province/all?offset=0&limit=200"
if ($null -eq $provinces) { return }
$p = MatchName $provinces $Province
$wards = Call-Ghn '3 WARD CATALOG' "$gateway/shiip/public-api/v3/master-data/ward/all-by-province-id?province_id=$($p._id)&offset=0&limit=200"
if ($null -eq $wards) { return }
$w = MatchName $wards $Ward
Write-Host "GHN canonical province: $(NameKey $p.name); ID: $($p._id)"
Write-Host "GHN canonical ward: $(NameKey $w.name); ID: $($w._id)"
$parcel = @{
    to_name='PrintKraft Demo'; to_phone=$phone; to_address="$address, $Ward, $Province";
    to_province_name=$p.name; to_ward_name=$w.name; is_new_to_address=$true;
    content='PrintKraft demo'; weight=500; length=20; width=15; height=10;
    service_type_id=2; payment_type_id=2; required_note='KHONGCHOXEMHANG'
}
if ((EnvValue 'GHN_CHECKOUT_USE_CAMPUS_ADDRESS') -eq 'true') {
    $parcel.from_address='Đại học Nông Lâm, Linh Xuân, Thủ Đức, TP. Hồ Chí Minh'
    $parcel.from_province_name='Hồ Chí Minh'
    $parcel.from_district_name='Thành Phố Thủ Đức'
    $parcel.from_ward_name='Phường Linh Xuân'
}
$preview = Call-Ghn '4 PREVIEW (no order created)' "$gateway/shiip/public-api/v2/shipping-order/preview" 'POST' $parcel
if ($null -ne $preview -and $null -ne $preview.total_fee) {
    Write-Host "Total fee: $($preview.total_fee) VND"
    Write-Host "Expected delivery: $($preview.expected_delivery_time)"
    Write-Host "RESULT: PREVIEW SUCCESS" -ForegroundColor Green
} else {
    Write-Host "RESULT: PREVIEW FAILED OR FEE MISSING" -ForegroundColor Red
}
Write-Host 'Done. Share only the failing step, HTTP status, code_message and redacted message. Never share credentials or personal data.'
