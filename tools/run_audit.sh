#!/usr/bin/env bash
# Reproduce the feasibility audit. Needs: python3, JDK 17+, curl.
# Put the two APKs in inputs/ (they are NOT committed): MIUISystemUIPlugin.apk, MiuiSystemUI.apk
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build data
for v in 29 34; do
  [ -s build/android$v.jar ] || curl -fsSL -o build/android$v.jar \
    "https://raw.githubusercontent.com/Sable/android-platforms/master/android-$v/android.jar"
done
python3 -I tools/dexrefs.py inputs/MIUISystemUIPlugin.apk data/plugin_refs.json
python3 -I - <<'PY'
import json
d=json.load(open("data/plugin_refs.json")); defined=set(d["defined"]); n=0
with open("build/framework_refs.tsv","w") as f:
    for c,m,p in d["methods"]:
        if c.startswith("Landroid/") and c not in defined and not c.startswith(("Landroidx/","Landroid/support")):
            f.write(f"{c}\t{m}\t{p}\n"); n+=1
print(n,"android.* method refs to check")
PY
javac -d build tools/ApiCheck.java
java -cp build ApiCheck build/android29.jar build/android34.jar build/framework_refs.tsv data/framework_result.tsv
cut -f1 data/framework_result.tsv | sort | uniq -c | sort -rn
python3 -I tools/hostsurface.py
