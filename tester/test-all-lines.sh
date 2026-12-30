#!/bin/bash
# Tests the midPoint lines locally, all of them at once: one install, then each line's tests (tester, static analysis,
# Kotest scenarios; 4.8 also the Kotest module and the examples) in a Maven of its own. CI does the same per line.
#
#   tester/test-all-lines.sh              every line (tester/midpoint-*)
#   tester/test-all-lines.sh 4.0 4.11     these lines
#
# A line's JDK: the directory in JDK<version>_HOME (JDK11_HOME, ...), else mise's temurin-<version>.
# Each test JVM takes up to 3 GB (tester/pom.xml), so all six lines need about 18 GB. Logs: target/test-all-lines/.
set -u
cd "$(dirname "$0")/.." || exit 1

# the JDK a line's tests run on (a new line: add it here)
jdk_of() {
    case $1 in
        4.0) echo 11 ;;
        4.4) echo 17 ;;
        4.8 | 4.9 | 4.10) echo 21 ;;
        4.11) echo 25 ;;
        *) echo "no JDK is listed for line $1 in $0" >&2; return 1 ;;
    esac
}

jdk_home() {
    local var="JDK$1_HOME"
    if [ -n "${!var:-}" ]; then
        echo "${!var}"
    elif ! mise where "java@temurin-$1" 2>/dev/null; then
        echo "no JDK $1: set $var, or mise install java@temurin-$1" >&2
        return 1
    fi
}

modules_of() {
    local m=tester/midpoint-$1,tester/static/midpoint-$1,tester/kotest/scenarios/midpoint-$1
    [ "$1" = 4.8 ] && m=$m,tester/kotest,examples/hr-ldap,examples/getting-started
    echo "$m"
}

lines="$*"
[ -n "$lines" ] || lines=$(ls -d tester/midpoint-*/ | sed 's#.*/midpoint-##; s#/$##' | sort -V)

build_jdk=$(jdk_home 21) || exit 1
all=
for line in $lines; do
    [ -d "tester/midpoint-$line" ] || { echo "no line $line (tester/midpoint-$line)" >&2; exit 1; }
    version=$(jdk_of "$line") || exit 1
    jdk_home "$version" >/dev/null || exit 1
    all=${all:+$all,}$(modules_of "$line")
done

logs=target/test-all-lines
mkdir -p "$logs"
options="-B -Pnon-lts -Dmaven.build.cache.skipCache=true"
start=$(date +%s)

# shellcheck disable=SC2086
JAVA_HOME=$build_jdk mvn $options install -DskipTests -pl "$all" -am >"$logs/install.log" 2>&1 \
    || { echo "install FAILED ($logs/install.log)"; exit 1; }
echo "install OK $(($(date +%s) - start))s"

pids=
for line in $lines; do
    (
        begin=$(date +%s)
        # 4.8's modules include the line-independent ones, built from their sources
        also=
        [ "$line" = 4.8 ] && also=-am
        # shellcheck disable=SC2086
        if JAVA_HOME=$(jdk_home "$(jdk_of "$line")") mvn $options test -pl "$(modules_of "$line")" $also \
            >"$logs/$line.log" 2>&1; then
            echo "$line OK $(($(date +%s) - begin))s"
        else
            echo "$line FAILED $(($(date +%s) - begin))s ($logs/$line.log)"
            exit 1
        fi
    ) &
    pids="$pids $!"
done
trap 'kill $pids 2>/dev/null' INT TERM

failed=0
for pid in $pids; do
    wait "$pid" || failed=1
done
echo "total $(($(date +%s) - start))s"
exit $failed
