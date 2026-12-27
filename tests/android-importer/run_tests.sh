#!/usr/bin/env bash
# Compiles the pure-Java importer (no Android APIs) and runs the offline tests.
# Needs python3 with 'cryptography' to generate the synthetic WAD.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
python3 "$here/make_synthetic_wad.py" "$work/data" >/dev/null
# javac is not installed here: use the in-JDK compiler through javax.tools.
cat > "$work/Javac.java" <<'JAVA'
import javax.tools.*;
public class Javac {
    public static void main(String[] a) {
        int rc = ToolProvider.getSystemJavaCompiler().run(null, null, null, a);
        System.exit(rc);
    }
}
JAVA
java "$work/Javac.java" -d "$work/classes" \
  "$repo/app/src/main/java/com/miichannel/android/importer/WadReader.java" \
  "$repo/app/src/main/java/com/miichannel/android/importer/U8Reader.java" \
  "$repo/app/src/main/java/com/miichannel/android/importer/GameImporter.java" \
  "$here/ImporterSelfTest.java"
java -cp "$work/classes" ImporterSelfTest "$work/data"
rc=$?
rm -rf "$work"
exit $rc
