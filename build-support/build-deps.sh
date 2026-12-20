#!/usr/bin/env bash
# Builds Paper API 26.4 (and brigadier, which it needs) and PlaceholderAPI from their public source and installs
# them into the local Maven repository (~/.m2), as io.papermc.paper:paper-api:26.4.local-SNAPSHOT and
# me.clip:placeholderapi:2.12.4-local. Only needed when repo.papermc.io and PlaceholderAPI's repository can't be
# reached. Requires JDK 25, git and Maven.
# Nothing built here goes inside the plugin jar; it's only used to compile against.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="${WORK:-$HOME/.cache/turret-deps}"
mkdir -p "$WORK"; cd "$WORK"

clone() { # repo dir full-commit
  if [ ! -d "$2/.git" ]; then mkdir -p "$2"; (cd "$2" && git init -q && git remote add origin https://github.com/$1.git); fi
  (cd "$2" && git fetch -q --depth 1 origin "$3" && git checkout -q FETCH_HEAD)
}

# 1. Mojang brigadier 1.3.11
clone Mojang/brigadier brigadier 9ba4f13c0fe82b07c08c2dc2d8043f075ffd0d98
rm -rf brig-out && mkdir brig-out
javac -nowarn --release 8 -d brig-out $(find brigadier/src/main/java -name '*.java')
jar cf brigadier.jar -C brig-out .
mvn -q -B install:install-file -Dfile=brigadier.jar -DgroupId=com.mojang -DartifactId=brigadier -Dversion=1.3.11 -Dpackaging=jar

# 2. paper-api 26.4 (PaperMC/Paper @ b714792, 2026-12-12)
clone PaperMC/Paper paper b7147929abeedb8609c44bfef76cdb0ea24cfe39
mkdir -p paperapi && sed "s|\${user.home}/src/paper|$WORK/paper|g" "$HERE/paper-api-pom.xml" > paperapi/pom.xml
(cd paperapi && mvn -q -B install -DskipTests)
echo "paper-api 26.4.local-SNAPSHOT installed"

# 3. PlaceholderAPI 2.12.4-dev (PlaceholderAPI/PlaceholderAPI @ 27ec162), the same build BattleDrones used.
#    Compiled with the classpath of its own few dependencies (papi-deps-pom.xml).
PAPER="$HOME/.m2/repository/io/papermc/paper/paper-api/26.4.local-SNAPSHOT/paper-api-26.4.local-SNAPSHOT.jar"
(cd paperapi && mvn -q -B dependency:build-classpath -Dmdep.outputFile="$WORK/paper-cp.txt")
clone PlaceholderAPI/PlaceholderAPI PlaceholderAPI 27ec162393ae4bf64f8acf9d991d2a0c14b1601a
mkdir -p papideps && cp "$HERE/papi-deps-pom.xml" papideps/pom.xml
(cd papideps && mvn -q -B dependency:build-classpath -Dmdep.outputFile="$WORK/papi-cp.txt")
rm -rf papi-out && mkdir papi-out
javac -nowarn --release 21 -proc:none -cp "$PAPER:$(cat "$WORK/paper-cp.txt"):$(cat "$WORK/papi-cp.txt")" -d papi-out \
  $(find PlaceholderAPI/src/main/java -name '*.java')
jar cf papi.jar -C papi-out .
mvn -q -B install:install-file -Dfile=papi.jar -DgroupId=me.clip -DartifactId=placeholderapi -Dversion=2.12.4-local -Dpackaging=jar
echo "placeholderapi 2.12.4-local installed"
