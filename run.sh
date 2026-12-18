#!/bin/sh
set -eu
CDPATH='' cd -P "$(dirname "$0")"

fail() { printf '%s\n' "$*" >&2; exit 1; }
usage() { echo "Usage: ./run.sh [paper|demo|--plan]"; }
[ "$#" -le 1 ] || { usage >&2; exit 2; }
case ${1-paper} in
    paper|demo|--plan) mode=${1-paper} ;;
    -h|--help) usage; exit 0 ;;
    *) usage >&2; exit 2 ;;
esac

jdk21() {
    [ -x "$1/bin/java" ] && [ -x "$1/bin/javac" ] &&
        "$1/bin/javac" -version 2>&1 | grep -Eq '^javac 21([.[:space:]]|$)' &&
        "$1/bin/java" -version 2>&1 | grep -Eq 'version "21([."]|$)'
}

# Prefer the selected JDK, then use the platform's common installation paths.
mac_java=''
if [ "$(uname -s)" = Darwin ]; then
    mac_java=$(/usr/libexec/java_home -v 21 2>/dev/null || true)
fi
compiler=$(command -v javac || true)
path_java=''
if [ -n "$compiler" ]; then
    resolved=$(readlink -f "$compiler" 2>/dev/null || printf '%s' "$compiler")
    path_java=$(dirname "$(dirname "$resolved")")
fi
found=''
for home in "${JAVA_HOME:-}" "$mac_java" "$path_java" /usr/lib/jvm/*21* \
    /opt/homebrew/opt/openjdk@21 /usr/local/opt/openjdk@21 /opt/jdk-21*; do
    if [ -n "$home" ] && jdk21 "$home"; then found=$home; break; fi
done
[ -n "$found" ] || fail "JDK 21 required. Install it and set JAVA_HOME to the JDK directory."
export JAVA_HOME="$found" PATH="$found/bin:$PATH" MAVEN_SKIP_RC=true
command -v mvn >/dev/null 2>&1 || fail "Install Apache Maven (3.9+ recommended) and add mvn to PATH."
mvn -v || fail "Maven could not start. Check JAVA_HOME and PATH."
if [ "$mode" = --plan ]; then
    mvn compile
    exec mvn exec:java -Dexec.mainClass=quantum.Main -Dexec.args=--plan
fi

if [ -d .venv ]; then
    set -- .venv/bin/python
elif [ -n "${PYTHON:-}" ]; then
    set -- "$PYTHON"
else
    set -- python3.12 python3 python
fi
for interpreter do
    if "$interpreter" -c 'import sys; sys.exit(sys.version_info[:2] != (3, 12))' 2>/dev/null; then
        exec "$interpreter" run.py "$mode"
    fi
done
[ ! -d .venv ] || fail "Incompatible .venv. Rename it and rerun with Python 3.12 installed."
fail "Python 3.12 required. Install it with venv support or set PYTHON to its executable."
