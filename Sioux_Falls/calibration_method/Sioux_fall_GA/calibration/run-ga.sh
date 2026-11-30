#!/usr/bin/env bash
# Linux/ECS launcher. No production work is launched without an explicit run/all command.
set -euo pipefail
project_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$project_dir"
if [[ -n "${JAVA_HOME:-}" ]]; then
  java_bin="$JAVA_HOME/bin/java"
else
  java_bin="$(command -v java)"
fi
java_options=(-Djava.awt.headless=true)
for setting in GA_DRIVER_XMX GA_WORKER_XMX; do
  value="${!setting:-}"
  if [[ -n "$value" && ! "$value" =~ ^[1-9][0-9]*[mMgG]$ ]]; then
    printf '%s must be a heap size such as 4096m or 8g\n' "$setting" >&2
    exit 2
  fi
done
if [[ -n "${GA_DRIVER_XMX:-}" ]]; then java_options+=("-Xmx$GA_DRIVER_XMX"); fi
if [[ -n "${GA_WORKER_XMX:-}" ]]; then export GA_WORKER_XMX; fi
jar_file="$project_dir/matsim-example-project-0.0.1-SNAPSHOT.jar"
if [[ ! -f "$jar_file" ]]; then printf 'Missing packaged JAR: %s\n' "$jar_file" >&2; exit 2; fi
case "${1:-}" in
  prepare)
    [[ $# -eq 1 ]] || exit 2
    command_args=(--prepare calibration)
    ;;
  run|plot)
    [[ $# -eq 2 && "$2" =~ ^[1-9]$ ]] || { printf 'Usage: bash calibration/run-ga.sh %s <1..9>\n' "$1" >&2; exit 2; }
    command_args=("--$1" "calibration/ga_$2.properties")
    ;;
  all)
    [[ $# -eq 1 ]] || exit 2
    command_args=(--all calibration)
    ;;
  *)
    printf 'Usage: bash calibration/run-ga.sh prepare | run <1..9> | plot <1..9> | all\n' >&2
    exit 2
    ;;
esac
exec "$java_bin" "${java_options[@]}" -cp "$jar_file" org.matsim.ga.RunGa "${command_args[@]}"
