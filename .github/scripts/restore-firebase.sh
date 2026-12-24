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
jq -es --arg project "$project" --arg package "$package" '
  select(length == 1) | .[0] |
  .project_info.project_number as $number |
  [.client[] | select(.client_info.android_client_info.package_name == $package)] as $clients |
  .project_info.project_id == $project and
  ($clients | length > 0) and
  all($clients[];
    (.client_info.mobilesdk_app_id |
      type == "string" and test("\\A1:[0-9]+:android:[0-9a-f]+\\z") and split(":")[1] == $number) and
    (.api_key[0].current_key | type == "string" and test("\\S")))
' "$tmp" > /dev/null || { printf '%s\n' "Firebase 설정이 $1 빌드와 맞지 않습니다." >&2; exit 1; }
mkdir -p "$(dirname "$config")"
mv "$tmp" "$config"
