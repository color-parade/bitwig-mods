#!/bin/sh
# Builds "Export: Batch Render" on a Mac, from a Patchbay (BML) tester install, and checks
# it offline with BML's own preparer. Follows Patchbay's docs/sdk/building.md, step by step.
#
#   sh build-mac.sh <BML folder> [macos-6.1.4 | macos-6.1.7] [path to Bitwig Studio.app]
#
#   <BML folder>  the unpacked Patchbay release, e.g. ~/Downloads/BML-0.36.0-dev.17-macos
#   variant       the Bitwig names the source is written in; must be the version you have
#                 installed. Default: macos-6.1.7. (macos-6.1.4 builds run on every version BML
#                 supports; macos-6.1.7 builds run on 6.1.7 only.)
#
# Needs a JDK 25 or newer (brew install openjdk). Writes build/batch-render (the installable folder)
# and build/batch-render-<version>.zip (add it in Patchbay with Mods > Add Mod...).
set -eu

BML=${1:?usage: sh build-mac.sh <BML folder> [macos-6.1.4|macos-6.1.7] [Bitwig Studio.app]}
VARIANT=${2:-macos-6.1.7}
APP=${3:-"/Applications/Bitwig Studio.app"}
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
BML=$(CDPATH= cd -- "$BML" && pwd)

SRC="$HERE/ports/$VARIANT/src"
MANIFEST="$HERE/ports/$VARIANT/mod.json"
[ -d "$SRC" ] || { echo "no source for $VARIANT (have: $(ls "$HERE/ports"))" >&2; exit 2; }

BIN="$APP/Contents/Java"
BITWIG="$BIN/bitwig.jar"
LIBS="$BIN/libs.jar"
[ -f "$BITWIG" ] || { echo "no bitwig.jar at $BITWIG" >&2; exit 2; }
KIT="$BML/modkit"
[ -f "$KIT/bml-modkit.jar" ] || { echo "no mod kit at $KIT" >&2; exit 2; }

INSTALLED=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$APP/Contents/Info.plist" 2>/dev/null || echo "?")
WANT=${VARIANT#macos-}
echo "Bitwig installed: $INSTALLED; building with $VARIANT names"
case "$INSTALLED" in
  "$WANT"*) ;;
  *) echo "warning: the $VARIANT names must match the installed Bitwig ($INSTALLED); the build will fail if they don't" >&2 ;;
esac

# Bitwig 6.1.7's jar and Patchbay's mod kit are Java 25 class files, so the compiler must be a
# JDK 25 or newer. Set JDK_HOME to choose one; otherwise the first JDK 25+ found is used.
major() { "$1" -version 2>&1 | head -1 | sed -E 's/[^0-9]*([0-9]+).*/\1/'; }
if [ -z "${JDK_HOME:-}" ]; then
  for h in "$APP"/Contents/PlugIns/JavaVM-*.bundle/Contents/Home \
           $(/usr/libexec/java_home -v 25+ 2>/dev/null) \
           /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home /opt/homebrew/opt/openjdk \
           /usr/local/opt/openjdk/libexec/openjdk.jdk/Contents/Home \
           /Library/Java/JavaVirtualMachines/*/Contents/Home; do
    if [ -x "$h/bin/javac" ] && [ "$(major "$h/bin/javac")" -ge 25 ] 2>/dev/null; then JDK_HOME="$h"; break; fi
  done
fi
if [ -z "${JDK_HOME:-}" ] || [ ! -x "$JDK_HOME/bin/javac" ]; then
  echo "No JDK 25 or newer found (javac on PATH: $(javac -version 2>&1))." >&2
  echo "Install one:   brew install openjdk      (then run this again)" >&2
  echo "or point to one: JDK_HOME=/path/to/jdk-25/Contents/Home sh $0 ..." >&2
  exit 3
fi
JAVAC="$JDK_HOME/bin/javac"; JAR="$JDK_HOME/bin/jar"; JAVA_FOR_KIT="$JDK_HOME/bin/java"
echo "JDK: $JDK_HOME ($("$JAVAC" -version 2>&1))"
WORK="$HERE/build/work"
OUT="$HERE/build/batch-render"
rm -rf "$WORK" "$OUT"
mkdir -p "$WORK/classes" "$OUT"

# 2. the compile jar (once per Bitwig version)
COMPILE="$HERE/build/bitwig-$INSTALLED-compile.jar"
[ -f "$COMPILE" ] || "$JAVA_FOR_KIT" -jar "$KIT/bml-modkit.jar" compile-jar "$BITWIG" "$COMPILE"

# 3. the frameworks' jars, from the BML install
DEPS=""
for f in action-menu-composition-framework preferences-composition-framework notifications-framework panel-management-framework; do
  J="$BML/mods/$f/helper.jar"
  [ -f "$J" ] || { echo "framework missing: $J" >&2; exit 2; }
  DEPS="$DEPS:$J"
done
DEPS=${DEPS#:}

# 4. compile
CP="$COMPILE:$LIBS:$KIT/bml-api.jar:$DEPS"
find "$SRC" -name '*.java' > "$WORK/sources.txt"
"$JAVAC" --release 21 -proc:none -encoding UTF-8 -implicit:none -sourcepath "$SRC" -cp "$CP" -d "$WORK/classes" @"$WORK/sources.txt"

# 5. finish: checks every @Hook against Bitwig's jar, writes hooks.json, rewrites the classes
OLDIFS=$IFS; IFS=:; set -- $DEPS; IFS=$OLDIFS
"$JAVA_FOR_KIT" -jar "$KIT/bml-modkit.jar" finish "$WORK/classes" "$WORK/hooks.json" "$BITWIG" "$LIBS" "$@"

# 6. helper.jar
"$JAR" --create --file "$OUT/helper.jar" -C "$WORK/classes" .

# 7. the finished mod.json
python3 "$HERE/tools/finish_manifest.py" "$MANIFEST" "$WORK/hooks.json" > "$OUT/mod.json"

# 8. README and package files; the source, as BML's mods ship it
cp "$HERE/README.md" "$OUT/"
cp -R "$HERE/package/." "$OUT/"
cp -R "$SRC" "$OUT/src"
cp "$HERE/build.json" "$OUT/"

VERSION=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["mod"]["version"])' "$MANIFEST")
ZIP="$HERE/build/batch-render-$VERSION.zip"   # the name Patchbay Launcher expects: <mod-id>-<version>.zip
rm -f "$ZIP"
(cd "$HERE/build" && zip -qr "$ZIP" batch-render)
echo "built $OUT"
echo "zip   $ZIP"
echo "for a GitHub release: commit build/batch-render/mod.json as batch-render/mod.json in the repository"

# Offline check: BML prepares Bitwig with this mod and its frameworks, without starting Bitwig.
CHECK="$WORK/check-mods"
mkdir -p "$CHECK"
cp -R "$OUT" "$CHECK/"
for f in action-menu-composition-framework preferences-composition-framework notifications-framework panel-management-framework; do
  cp -R "$BML/mods/$f" "$CHECK/"
done
echo "offline check (look for PREPARE_OK):"
sh "$BML/loader/prepare-mod.sh" "$BIN" "$CHECK" || { echo "offline check FAILED: see the lines above" >&2; exit 1; }
