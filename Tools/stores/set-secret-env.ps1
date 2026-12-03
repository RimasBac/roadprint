# Store one secret as a Windows user environment variable without showing it.
# Usage: powershell -ExecutionPolicy Bypass -File Tools\stores\set-secret-env.ps1 REVENUECAT_API_KEY
# The value is typed or pasted at a hidden prompt; it is never echoed, logged or written to a file.
# New Claude/terminal sessions see it after the app is restarted.
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("REVENUECAT_API_KEY", "ASC_KEY_P8", "PLAY_SERVICE_ACCOUNT_JSON")]
    [string]$Name
)

$secure = Read-Host "Paste the value for $Name (hidden), then press Enter" -AsSecureString
$value = [Net.NetworkCredential]::new("", $secure).Password
if ([string]::IsNullOrWhiteSpace($value)) {
    Write-Host "Nothing entered; $Name not changed."
    exit 1
}
if ($Name -eq "REVENUECAT_API_KEY" -and -not $value.StartsWith("sk_")) {
    Write-Host "That doesn't look like a RevenueCat secret key (it should start with sk_). Not saved."
    exit 1
}
[Environment]::SetEnvironmentVariable($Name, $value.Trim(), "User")
Write-Host "$Name saved for your Windows user ($($value.Trim().Length) characters). Restart the Claude app to use it."
