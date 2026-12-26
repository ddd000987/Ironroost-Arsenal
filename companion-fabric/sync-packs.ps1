# Re-exports compiled modern & vanilla resource packs + exact SHA-1 hashes from Ironroost-Arsenal
# into companion-fabric/src/main/generated/ so the Fabric mod embeds the exact server pack assets.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\java.exe" } else { "java" }
$m2 = Join-Path $env:USERPROFILE ".m2\repository"

$paperJar = Get-ChildItem (Join-Path $m2 "io\papermc\paper\paper-api") -Recurse -Filter "paper-api-*.jar" |
        Where-Object { $_.Name -notlike "*-sources.jar" -and $_.Name -notlike "*-javadoc.jar" } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
# the newest version of a library in the local repository (an old snakeyaml or gson doesn't fit Paper's classes)
function Find-Library($folder, $name) {
    Get-ChildItem (Join-Path $m2 $folder) -Recurse -Filter "$name-*.jar" |
            Where-Object { $_.Name -match "^$([regex]::Escape($name))-(\d+(\.\d+)+)(-jre)?\.jar$" } |
            Sort-Object { [version]($_.Name -replace '^.*?-(\d+(\.\d+)+)(-jre)?\.jar$', '$1') } -Descending |
            Select-Object -First 1 -ExpandProperty FullName
}
$yamlJar = Find-Library "org\yaml\snakeyaml" "snakeyaml"
$gsonJar = Find-Library "com\google\code\gson\gson" "gson"
$guavaJar = Find-Library "com\google\guava\guava" "guava"
$advJar = Find-Library "net\kyori\adventure-api" "adventure-api"
$advKeyJar = Find-Library "net\kyori\adventure-key" "adventure-key"

$cp = @(
    (Join-Path $root "target\classes"),
    $paperJar, $yamlJar, $gsonJar, $guavaJar, $advJar, $advKeyJar
) -join ";"

& $java -cp $cp tw.sunlittown.ironroost.gun.pack.PackBundleExporter (Join-Path $PSScriptRoot "src\main\generated")
if ($LASTEXITCODE -ne 0) { throw "The packs were not exported." }
