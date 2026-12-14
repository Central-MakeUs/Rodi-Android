import json
import os
from pathlib import Path
from typing import Optional

import requests

PACKAGE_NAME = "com.dororong.rodi"
TRACK_NAME = "production"
STORE_URL = f"https://play.google.com/store/apps/details?id={PACKAGE_NAME}"
STATE_FILE = Path(__file__).parent / "playstore-state.json"
PUBLISHED_STATE = "RELEASE_LIFECYCLE_STATE_PUBLISHED"
PLAY_SCOPE = "https://www.googleapis.com/auth/androidpublisher"


def load_state() -> dict:
    return json.loads(STATE_FILE.read_text())


def save_state(state: dict) -> None:
    STATE_FILE.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n")


def fetch_production_releases(service_account_json: str) -> list[dict]:
    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    credentials = service_account.Credentials.from_service_account_info(
        json.loads(service_account_json),
        scopes=[PLAY_SCOPE],
    )
    url = (
        "https://androidpublisher.googleapis.com/androidpublisher/v3/"
        f"applications/{PACKAGE_NAME}/tracks/{TRACK_NAME}/releases"
    )
    response = AuthorizedSession(credentials).get(url, timeout=20)
    response.raise_for_status()
    return response.json().get("releases", [])


def release_version_code(release: dict) -> Optional[int]:
    version_codes = [
        int(artifact["versionCode"])
        for artifact in release.get("activeArtifacts", [])
        if "versionCode" in artifact
    ]
    return max(version_codes) if version_codes else None


def find_latest_unnotified_release(
    releases: list[dict], last_notified_version_code: int
) -> Optional[tuple[int, dict]]:
    """프로덕션 트랙에서 게시 완료된 릴리스 중 아직 알리지 않은 가장 새 버전을 찾는다.

    develop의 versionCode와 무관하게 Play에 실제로 게시된 버전을 기준으로 삼아,
    이전 버전이 심사 중일 때 다음 버전으로 올려도 이전 버전의 게시 알림이 빠지지 않게 한다.
    """
    candidates = []
    for release in releases:
        if release.get("releaseLifecycleState") != PUBLISHED_STATE:
            continue
        version_code = release_version_code(release)
        if version_code is not None and version_code > last_notified_version_code:
            candidates.append((version_code, release))
    if not candidates:
        return None
    return max(candidates, key=lambda candidate: candidate[0])


def build_notification(target_version_code: int, release: dict) -> str:
    return (
        "📢 **Rodi 플레이스토어 출시 감지됨**\n"
        f"- versionCode: {target_version_code}\n"
        f"- 트랙: {release.get('track', TRACK_NAME)}\n"
        f"- 링크: {STORE_URL}"
    )


def notify_discord(message: str) -> None:
    webhook_url = os.environ["DISCORD_WEBHOOK_URL"]
    response = requests.post(webhook_url, json={"content": message}, timeout=10)
    response.raise_for_status()


def main() -> None:
    service_account_json = os.environ.get("GOOGLE_PLAY_SERVICE_ACCOUNT_JSON")
    if not service_account_json:
        raise RuntimeError("GOOGLE_PLAY_SERVICE_ACCOUNT_JSON secret is required")

    state = load_state()
    last_notified_version_code = state["lastNotifiedVersionCode"]
    print(f"Last notified versionCode: {last_notified_version_code}")

    releases = fetch_production_releases(service_account_json)
    latest = find_latest_unnotified_release(releases, last_notified_version_code)
    if not latest:
        print("No newly published production release")
        return

    version_code, release = latest
    print(f"Newly published versionCode: {version_code}")
    notify_discord(build_notification(version_code, release))
    state["lastNotifiedVersionCode"] = version_code
    save_state(state)
    print("Discord notification sent")


if __name__ == "__main__":
    main()
