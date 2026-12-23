import argparse
import json
import re
from pathlib import Path
from zipfile import ZipFile


parser = argparse.ArgumentParser()
parser.add_argument("--archived", action="store_true", help="보관된 빌드의 앱 ID로 매핑 전송 검증")
args = parser.parse_args()

app_id = Path("app/build/gmpAppId/release.txt").read_text().strip()
if not re.fullmatch(r"1:[0-9]+:android:[0-9a-f]+", app_id):
    raise SystemExit("빌드의 Firebase 앱 ID 형식이 잘못됐습니다.")
if not args.archived:
    config = json.loads(Path("app/src/release/google-services.json").read_text())
    expected_id = next(
        client["client_info"]["mobilesdk_app_id"]
        for client in config["client"]
        if client["client_info"]["android_client_info"]["package_name"] == "com.dororong.rodi"
    )
    if app_id != expected_id:
        raise SystemExit("빌드의 앱 ID가 운영 Firebase 설정과 다릅니다.")

outputs = Path("app/build/outputs")
mapping_id = Path("app/build/crashlytics/release/mappingFileId.txt").read_text().strip()
if not mapping_id.strip("0") or not (outputs / "mapping/release/mapping.txt").stat().st_size:
    raise SystemExit("릴리스 난독화 매핑 또는 식별자가 비어 있습니다.")

for pattern, manifest, resources, encoding in [
    ("apk/release/*.apk", "AndroidManifest.xml", "resources.arsc", "utf-16le"),
    ("bundle/release/*.aab", "base/manifest/AndroidManifest.xml", "base/resources.pb", "utf-8"),
]:
    artifacts = list(outputs.glob(pattern))
    if not artifacts:
        raise SystemExit(f"배포 파일이 없습니다. {pattern}")
    for artifact in artifacts:
        with ZipFile(artifact) as archive:
            data = archive.read(resources)
            if app_id.encode() not in data and app_id.encode(encoding) not in data:
                raise SystemExit(f"{artifact.name}에 운영 Firebase 앱 ID가 없습니다.")
            if mapping_id.encode() not in data and mapping_id.encode(encoding) not in data:
                raise SystemExit(f"{artifact.name}에 같은 빌드의 난독화 매핑 ID가 없습니다.")
            if "com.google.firebase.crashlytics.CrashlyticsRegistrar".encode(encoding) not in archive.read(manifest):
                raise SystemExit(f"{artifact.name}에 Crashlytics 등록 정보가 없습니다.")
        print(f"{artifact.name} 운영 Firebase 앱 ID와 Crashlytics 확인 완료")
