# Vytvorí vlastný podpisový kľúč aplikácie Priestor a prevedie vás nastavením.
# Kľúč aj heslo vzniknú iba na tomto počítači. Skript nič nikam neposiela – do GitHubu ich vložíte sami.
#
# Spustenie (PowerShell v priečinku, kde je tento súbor):
#   powershell -ExecutionPolicy Bypass -File .\podpisovy-kluc.ps1

$ErrorActionPreference = 'Stop'
$repo = 'https://github.com/jurozachar-rgb/Priestor'
$dir = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'Priestor-kluc'
$jks = Join-Path $dir 'priestor.jks'

# 1. Nástroj keytool (súčasť Javy alebo Android Studia)
$candidates = @()
$cmd = Get-Command keytool -ErrorAction SilentlyContinue
if ($cmd) { $candidates += $cmd.Source }
if ($env:JAVA_HOME) { $candidates += (Join-Path $env:JAVA_HOME 'bin\keytool.exe') }
$candidates += 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
$candidates += Get-ChildItem 'C:\Program Files\Eclipse Adoptium\*\bin\keytool.exe', 'C:\Program Files\Java\*\bin\keytool.exe' -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName }
$keytool = $candidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $keytool) {
    Write-Host 'Chýba Java. Nainštalujte ju príkazom nižšie, otvorte nové okno PowerShell a spustite skript znova:' -ForegroundColor Yellow
    Write-Host '  winget install EclipseAdoptium.Temurin.17.JRE'
    exit 1
}

# 2. Existujúci kľúč nikdy neprepíšeme – bez neho by sa aplikácia nedala aktualizovať.
if (Test-Path $jks) {
    Write-Host "Kľúč už existuje: $jks" -ForegroundColor Yellow
    $secure = Read-Host 'Heslo ku kľúču' -AsSecureString
    $pass = (New-Object System.Net.NetworkCredential('', $secure)).Password
} else {
    New-Item -ItemType Directory -Force $dir | Out-Null
    $alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789'
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $pass = ''
    while ($pass.Length -lt 28) {
        $b = New-Object byte[] 1
        $rng.GetBytes($b)
        if ($b[0] -lt 228) { $pass += $alphabet[$b[0] % 57] }   # 228 = 4 x 57, aby boli znaky rovnako pravdepodobné
    }
    $env:PRIESTOR_KEY_PASS = $pass
    & $keytool -genkeypair -storetype PKCS12 -keystore $jks -alias priestor -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=Priestor' '-storepass:env' PRIESTOR_KEY_PASS
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $jks)) { throw 'Kľúč sa nepodarilo vytvoriť.' }
    Write-Host "Kľúč je vytvorený: $jks" -ForegroundColor Green
}

# 3. Odtlačky (nie sú tajné)
$env:PRIESTOR_KEY_PASS = $pass
$out = & $keytool '-J-Duser.language=en' -list -v -keystore $jks -alias priestor '-storepass:env' PRIESTOR_KEY_PASS
Remove-Item Env:PRIESTOR_KEY_PASS
if ($LASTEXITCODE -ne 0) { $out | Write-Host; throw 'Kľúč sa nepodarilo otvoriť (výpis vyššie).' }
$sha1 = (($out | Select-String 'SHA-?1:\s*([0-9A-F:]+)').Matches[0].Groups[1].Value)
$sha256 = (($out | Select-String 'SHA-?256:\s*([0-9A-F:]+)').Matches[0].Groups[1].Value)
if (-not $sha1 -or -not $sha256) { $out | Write-Host; throw 'V kľúči sa nenašli odtlačky (výpis vyššie).' }
Set-Content (Join-Path $dir 'odtlacky.txt') "SHA-1:   $sha1`r`nSHA-256: $sha256" -Encoding UTF8

function Step($text) { Write-Host ''; Write-Host $text -ForegroundColor Cyan }

Step '1/5  HESLO SI ULOŽTE DO SPRÁVCU HESIEL. Je v schránke, stačí ho vložiť.'
Set-Clipboard $pass
Read-Host '     Keď je uložené, stlačte Enter'

Step '2/5  Firebase: Project settings, Android aplikácia sk.kvz.priestor, Add fingerprint. V schránke je SHA-1:'
Write-Host "     $sha1"
Write-Host '     Bez tohto kroku sa v novej verzii nebude dať prihlásiť.'
Set-Clipboard $sha1
Start-Process 'https://console.firebase.google.com/project/td-app-67ad6/settings/general'
Read-Host '     Keď je pridaný, stlačte Enter'

Step '3/5  GitHub: New repository secret, Name: SIGNING_KEYSTORE, Secret: vložiť zo schránky (samotný kľúč)'
Set-Clipboard ([Convert]::ToBase64String([IO.File]::ReadAllBytes($jks)))
Start-Process "$repo/settings/secrets/actions/new"
Read-Host '     Keď je uložený, stlačte Enter'

Step '4/5  GitHub: ešte raz New repository secret, Name: SIGNING_PASSWORD, Secret: vložiť zo schránky (heslo)'
Set-Clipboard $pass
Start-Process "$repo/settings/secrets/actions/new"
Read-Host '     Keď je uložený, stlačte Enter'
Set-Clipboard ' '

Step '5/5  GitHub: Build, Run workflow. Vznikne verzia podpísaná novým kľúčom.'
Start-Process "$repo/actions/workflows/build.yml"

Write-Host ''
Write-Host 'Nakoniec:' -ForegroundColor Green
Write-Host "  - Priečinok $dir zálohujte mimo tohto počítača. Kto kľúč stratí, aplikáciu už neaktualizuje."
Write-Host '  - V každom telefóne starú aplikáciu odinštalujte a nainštalujte novú. Dáta sú v cloude, po prihlásení sa vrátia.'
Write-Host '  - Súbor odtlacky.txt nie je tajný – pošlite ho Claudovi, doplní ho do webu, aby odkazy s pozvánkou otvárali aplikáciu.'
Write-Host '  - Kľúč ani heslo nikdy nedávajte do repozitára ani do chatu.'
