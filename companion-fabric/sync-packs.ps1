# Re-exports compiled modern & vanilla resource packs + exact SHA-1 hashes from Ironroost-Arsenal
# into companion-fabric/src/main/generated/ so the Fabric mod embeds the exact server pack assets.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\java.exe" } else { "java" }
$m2 = Join-Path $env:USERPROFILE ".m2\repository"

$paperJar = Get-ChildItem (Join-Path $m2 "io\papermc\paper\paper-api") -Recurse -Filter "paper-api-*.jar" |
        Where-Object { $_.Name -notlike "*-sources.jar" -and $_.Name -notlike "*-javadoc.jar" } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
$yamlJar = Get-ChildItem (Join-Path $m2 "org\yaml\snakeyaml") -Recurse -Filter "snakeyaml-*.jar" |
        Select-Object -First 1 -ExpandProperty FullName
$gsonJar = Get-ChildItem (Join-Path $m2 "com\google\code\gson\gson") -Recurse -Filter "gson-*.jar" |
        Select-Object -First 1 -ExpandProperty FullName
$guavaJar = Get-ChildItem (Join-Path $m2 "com\google\guava\guava") -Recurse -Filter "guava-*.jar" |
        Select-Object -First 1 -ExpandProperty FullName
$advJar = Get-ChildItem (Join-Path $m2 "net\kyori\adventure-api") -Recurse -Filter "adventure-api-*.jar" |
        Select-Object -First 1 -ExpandProperty FullName
$advKeyJar = Get-ChildItem (Join-Path $m2 "net\kyori\adventure-key") -Recurse -Filter "adventure-key-*.jar" |
        Select-Object -First 1 -ExpandProperty FullName

$cp = @(
    (Join-Path $root "target\classes"),
    $paperJar, $yamlJar, $gsonJar, $guavaJar, $advJar, $advKeyJar
) -join ";"

& $java -cp $cp tw.sunlittown.ironroost.gun.pack.PackBundleExporter (Join-Path $PSScriptRoot "src\main\generated")
