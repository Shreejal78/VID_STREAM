param(
    [switch]$RunTests = $true,
    [switch]$SelfContained = $true
)

$ErrorActionPreference = "Stop"
Push-Location "$PSScriptRoot\..\windows"
try {
    dotnet restore AuraCast.sln
    dotnet build AuraCast.sln -c Release --no-restore
    if ($RunTests) {
        dotnet test AuraCast.Tests\AuraCast.Tests.csproj -c Release --no-build
    }
    dotnet publish AuraCast.Desktop\AuraCast.Desktop.csproj `
        -c Release `
        -r win-x64 `
        --self-contained:$SelfContained `
        -p:PublishSingleFile=false `
        -o ..\dist\windows\portable-win-x64
    Write-Host "Windows portable build ready at dist\windows\portable-win-x64"
} finally {
    Pop-Location
}
