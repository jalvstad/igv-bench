#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"

usage() {
    cat <<EOF
Usage: ./bench.sh <command> [filter]

Commands:
  --record-golden        Generate synthetic data and record golden hashes from ../igv
  --verify               Run ../igv unit tests + golden pixel/data verification
  --verify-golden        Run only golden pixel/data verification (fast gate)
  --profile              Run steady-state workload under JFR and print diagnostic digest
  --fast [filter]        Run JMH benchmarks (fast mode, -prof gc)
  --confirm [filter]     Run JMH benchmarks (confirmation mode, 5 forks, -prof gc)
EOF
}

cmd="${1:-}"
filter="${2:-.*}"

case "$cmd" in
    --record-golden)
        ./gradlew --no-daemon generateData verifyGolden -PrecordGolden
        ;;
    --verify-golden)
        ./gradlew --no-daemon verifyGolden
        ;;
    --verify)
        ./gradlew --no-daemon verifyGolden
        (cd ../igv && ./gradlew --no-daemon test)
        ;;
    --profile)
        ./gradlew --no-daemon profileJfr jfrDigest
        ;;
    --fast)
        ./gradlew --no-daemon jmh -PjmhMode=fast -PjmhFilter="$filter"
        ;;
    --confirm)
        ./gradlew --no-daemon jmh -PjmhMode=confirm -PjmhFilter="$filter"
        ;;
    *)
        usage
        exit 1
        ;;
esac
