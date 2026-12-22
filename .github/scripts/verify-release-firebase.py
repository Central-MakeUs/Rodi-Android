import json
from pathlib import Path
from zipfile import ZipFile


config = json.loads(Path("app/src/release/google-services.json").read_text())
app_id = next(
    client["client_info"]["mobilesdk_app_id"]
    for client in config["client"]
    if client["client_info"]["android_client_info"]["package_name"] == "com.dororong.rodi"
)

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
