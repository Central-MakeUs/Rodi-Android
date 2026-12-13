import importlib.util
import unittest
from pathlib import Path


SCRIPT_PATH = Path(__file__).with_name("check_playstore_update.py")
SPEC = importlib.util.spec_from_file_location("playstore_watch", SCRIPT_PATH)
playstore_watch = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(playstore_watch)

PUBLISHED = "RELEASE_LIFECYCLE_STATE_PUBLISHED"
IN_REVIEW = "RELEASE_LIFECYCLE_STATE_IN_REVIEW"


class PlayStoreWatchTest(unittest.TestCase):
    def test_picks_newest_published_release_above_last_notified(self) -> None:
        releases = [
            {"activeArtifacts": [{"versionCode": 28}], "releaseLifecycleState": PUBLISHED},
            {"activeArtifacts": [{"versionCode": "29"}], "releaseLifecycleState": PUBLISHED},
        ]

        version_code, _ = playstore_watch.find_latest_unnotified_release(releases, 27)

        self.assertEqual(29, version_code)

    def test_finds_previous_release_published_after_version_bump(self) -> None:
        # develop은 이미 29인데 28이 뒤늦게 게시된 경우에도 28을 알린다
        releases = [
            {"activeArtifacts": [{"versionCode": 28}], "releaseLifecycleState": PUBLISHED},
            {"activeArtifacts": [{"versionCode": 29}], "releaseLifecycleState": IN_REVIEW},
        ]

        version_code, _ = playstore_watch.find_latest_unnotified_release(releases, 27)

        self.assertEqual(28, version_code)

    def test_ignores_releases_not_yet_published(self) -> None:
        releases = [{"activeArtifacts": [{"versionCode": 29}], "releaseLifecycleState": IN_REVIEW}]

        self.assertIsNone(playstore_watch.find_latest_unnotified_release(releases, 28))

    def test_ignores_already_notified_release(self) -> None:
        releases = [{"activeArtifacts": [{"versionCode": 28}], "releaseLifecycleState": PUBLISHED}]

        self.assertIsNone(playstore_watch.find_latest_unnotified_release(releases, 28))

    def test_notification_names_target_version_and_track(self) -> None:
        message = playstore_watch.build_notification(6, {"track": "production"})

        self.assertIn("versionCode: 6", message)
        self.assertIn("트랙: production", message)


if __name__ == "__main__":
    unittest.main()
