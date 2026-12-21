#!/usr/bin/env bash
set -euo pipefail

case "$1" in
  dev) project=rodi-dev; package=com.dororong.rodi.dev ;;
  release) project=rodi-prod; package=com.dororong.rodi ;;
  *) exit 1 ;;
esac

umask 077
config="app/src/$1/google-services.json"
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
printf '%s' "${GOOGLE_SERVICES_BASE64:?Firebase 설정이 없습니다}" | base64 --decode > "$tmp"
jq -e --arg project "$project" --arg package "$package" '
  .project_info.project_id == $project and
  any(.client[];
    .client_info.android_client_info.package_name == $package and
    (.client_info.mobilesdk_app_id | contains(":android:")) and
    (.api_key[0].current_key | length > 0))
' "$tmp" > /dev/null || { printf '%s\n' "Firebase 설정이 $1 빌드와 맞지 않습니다." >&2; exit 1; }
mkdir -p "$(dirname "$config")"
mv "$tmp" "$config"
