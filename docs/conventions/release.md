# 릴리스

> Rodi가 의도적으로 유지하는 **프로젝트 고유 규칙**이다. 프로젝트 무관 규범은 전역 스킬
> `/git-release-publish`에 있고, 여기 규칙이 그것과 충돌하면 **이 문서가 우선**한다.
> 수치는 적지 않는다 — 재검증 명령으로 대체한다(→ `README.md`).
>
> 이 문서는 `release.yml`과 과거 릴리스에서 **역추적해 정본화한 것이다(2026-09-16).**
> 그전에는 관례가 문서로 없어서 세션마다 형식을 다시 추측했다.

## 태그를 푸시하면 GitHub Release가 생성된다

`v*.*.*` 태그를 푸시하면 `release.yml`이 버전을 검증하고 테스트·린트·빌드와
APK·AAB 서명 검사를 거쳐 두 파일을 GitHub Release에 첨부한다. 사전 출시 표시도
워크플로가 정한다. 게시 후에는 같은 빌드의 Crashlytics 매핑 전송 결과를 확인한다.

**릴리스 본문은 담당자가 직접 작성한다.** `generate_release_notes: false`이므로
아래 본문 형식에 맞춰 문구를 준비하고 게시된 버전과 본문을 확인한다.
GitHub 게시 결과와 Google Play의 버전·트랙·배포 상태는 따로 확인한다.

**정본**: `.github/workflows/release.yml` — 앵커 `softprops/action-gh-release`

### Firebase 설정과 배포 전 검증

Firebase 콘솔에서 Android 앱의 `google-services.json`을 다시 발급받으면 해당 GitHub Actions
저장소 비밀값도 갱신한다. 파일 전체를 줄바꿈 없이 Base64로 인코딩해 저장한다. 원본은 Git에서 제외한다.

| 작업 | Firebase 프로젝트와 패키지 | 저장소 비밀값 |
| --- | --- | --- |
| `develop` 푸시 후 개발 빌드 | `rodi-dev` · `com.dororong.rodi.dev` | `FIREBASE_DEV_GOOGLE_SERVICES_BASE64` |
| 태그 및 수동 릴리스 빌드 | `rodi-prod` · `com.dororong.rodi` | `FIREBASE_PROD_GOOGLE_SERVICES_BASE64` |

로컬 설정은 `app/src/dev/google-services.json`과 `app/src/release/google-services.json`에만 둔다.
모듈 루트의 `app/google-services.json`은 사용하지 않는다.
PR 빌드는 Firebase 설정 없이 실행한다. 릴리스에서는 운영 설정 복원에 실패하거나 서명된 APK와
AAB에 운영 앱 ID 또는 Crashlytics 등록 정보가 없으면 게시 전에 중단한다.
배포 전에는 Actions의 Release에서 대상 브랜치를 선택하고 `verify_only`를 켠다.
이 모드는 난독화 매핑과 산출물 업로드를 생략한다. 로컬 빌드에서도 매핑은 생성하되 전송은 건너뛴다.

일반 실행은 서명과 Firebase 앱 ID, 매핑 ID를 검사하고 산출물을 보관한다. 태그 실행은 GitHub 릴리스 게시까지
성공한 뒤에만 별도 작업(`upload_mapping`)에서 같은 빌드의 매핑을 전송한다. 수동 일반 실행은 산출물 보관 후 전송한다.
빌드에서 운영 설정과 대조한 Firebase 앱 ID(`gmpAppId/release.txt`)를 매핑과 함께 보관한다.
전송할 때는 최신 설정을 다시 받지 않고 원본 APK와 AAB에서 보관된 ID를 확인한다.
운영 설정을 교체해도 원래 앱으로 전송하며, 원래 Firebase 앱이 삭제되면 이 절차로 복구할 수 없다.
전송 실패 시 게시된 파일은 유지되지만 오류 기록을 원래 코드로 해석하지 못할 수 있다.
복구할 때는 원래 실행에서 빌드(`release`)가 성공했고 산출물이 남아 있는지 확인한다.
전체 재실행은 매핑 ID가 바뀔 수 있으므로 [해당 작업만 다시 실행한다](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs).

- 파일이 일부 공개된 뒤 게시가 실패하거나 취소됐다면 `publish`를 다시 실행한다. 원래 서명 파일을 다시 게시한 뒤 `upload_mapping` 성공까지 확인한다.
- 게시가 성공하고 매핑 전송만 실패하거나 중단됐다면 `upload_mapping`만 다시 실행한다.
- 원본 산출물이 만료되면 이 절차로 복구할 수 없다. 새 빌드의 매핑을 대신 쓰지 않는다.

## 버전은 두 곳에 있고 태그와 일치해야 한다

- `app/build.gradle.kts` — `versionCode`, `versionName`
- `docs/PROJECT.md` — 빌드/버전 항목

**왜**: 워크플로의 Validate 단계가 태그 이름(`v` 제거)과 `versionName`을 비교해 다르면
빌드 전에 멈춘다. 실제로 범프 커밋이 만들어지지 않은 채 태그만 걸려 35초 만에 실패한 적이
있다(2026-09-16). 그때 Release 자체가 안 만들어져서 증상은 "릴리스 노트가 안 붙는다"로 보였다.

**순서**: 범프 커밋 → develop 머지 → **머지된 develop에서 versionName 확인** → 태그. 태그를
먼저 걸지 않는다.

```bash
git switch develop && git pull
grep -n 'versionName\|versionCode' app/build.gradle.kts   # 워크플로가 검증하는 곳
grep -n 'versionName' docs/PROJECT.md                     # 워크플로가 검증하지 않는 곳
git tag v<version> && git push origin v<version>
```

`docs/PROJECT.md`는 Validate 단계가 보지 않는다. 여기가 옛 버전인 채로 태그를 걸어도 릴리스는
성공하고 문서만 조용히 어긋난다. 그래서 눈으로 확인하는 대상이 두 곳이다.

**주의**: `sed`로 버전을 치환할 때 `versionName = ` 패턴으로 한정한다. 범위를 넓히면
`gradle/libs.versions.toml`의 `baselineProfilePlugin`(같은 형태의 버전 문자열)까지 바뀐다.

## 범프는 전용 브랜치에서 PR로 올린다

| 무엇 | 형식 |
|---|---|
| 브랜치 | `build/<version>-version-bump` |
| 커밋 | `build: <version> 버전 반영` |
| PR 제목 | `[build] <version> 버전 반영` |
| 머지 | squash |

범프 브랜치는 머지 후에도 **지우지 않는다** — 과거 범프 브랜치가 전부 남아 있는 것이 이
리포의 패턴이다.

**재검증**:
```bash
git branch -r | grep 'build/.*-version-bump'
```

## alpha·beta·rc 태그는 prerelease로 나간다

`release.yml`이 태그 이름으로 판정한다. 손으로 켜지 않는다.

```yaml
prerelease: ${{ contains(github.ref_name, '-alpha') || contains(github.ref_name, '-beta') || contains(github.ref_name, '-rc') }}
```

**왜**: 이 판정은 태그 이름만 보면 끝나므로 사람이 기억할 일이 아니다(PROJECT.md — 자동
판정 가능한 규칙은 CI가 판정자). 판정이 없던 동안 `v1.5.0-alpha02`가 정식 릴리스로 올라가
나중에 손으로 고쳤다.

**정본**: `.github/workflows/release.yml` — 앵커 `prerelease: `

## 릴리스 본문은 사람이 쓴다 — PR 목록을 붙이지 않는다

`release.yml`은 `generate_release_notes: false`다. 본문은 사용자가 겪는 말로 직접 쓴다.

```
## v<version>
<한 줄 요약 — 이번 릴리스가 무엇인지>

### 새로운 기능      (없으면 생략)
### 개선 사항        (없으면 생략. 내부 구조 정리도 여기에 한 줄로)
### 수정 사항        <증상> 수정 — <원인/결과>
### 빌드 정보         Package / Version / Version code / minSdk / targetSdk / compileSdk
### 첨부 파일         app-release.aab, app-release.apk
```

**왜 PR 목록을 붙이지 않나**: 릴리스 노트를 읽는 사람은 테스터와 기획자다. `[refactor] …`
PR 제목 30줄은 그들에게 의미가 없고, 손으로 쓴 요약을 아래로 밀어낸다. 자세한 변경 이력은
GitHub의 Commits·Compare 화면에 이미 있다.

**어긋났던 구간**: `generate_release_notes: true`는 워크플로가 생긴 2026-07-01부터 켜져 있었고,
v1.4.1까지는 릴리스 때마다 자동 생성분을 지우고 손으로 쓴 본문으로 덮었다. v1.4.2~v1.5.0-alpha02는
지우지 않아 `## What's Changed`가 남았다. 2026-09-16에 옵션을 끄고 alpha02 본문을 되돌렸다.

본문은 파일로 써서 넘긴다. 백틱이 많아 인라인 문자열로 넣으면 셸에서 깨진다.

```bash
gh release edit v<version> --notes-file <파일>
gh release view v<version> --json body --jq '.body|split("\n")|map(select(test("^#{2,3} ")))|join(" / ")'
```

**정본**: 형식이 어긋나기 전 릴리스 — `gh release view v1.4.1`, `gh release view v1.4.0`

## 올라간 뒤 확인하는 것

Play Console에 올리기 전에 첨부 파일을 직접 받아 확인한다. CI의 서명 검증은 빌드 산출물을
보지만, **Release에 붙은 파일이 그 산출물인지**는 따로 확인해야 한다.

```bash
gh release download v<version> -D /tmp/rel
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"   # 맥 로컬엔 ANDROID_HOME이 없을 수 있다
BT="$(ls "$SDK/build-tools" | sort -V | tail -1)"
"$SDK/build-tools/$BT/aapt2" dump badging /tmp/rel/app-release.apk | head -3
"$SDK/build-tools/$BT/apksigner" verify --print-certs /tmp/rel/app-release.apk
jarsigner -verify /tmp/rel/app-release.aab
```

보는 것: `package`·`versionCode`·`versionName`이 태그와 맞는지, 서명 인증서 SHA-256이
**직전 릴리스와 같은지**. 키가 다르면 Play Console이 업로드를 거부한다.

## CI 및 출시 보고서 확인

실행 기록을 요약할 때는 이미 확보한 JSON만 사용한다. 아래 명령은 파일을 읽고 결과를 출력한다.

```bash
python3 -I -B .github/scripts/delivery_report.py ci attempts.json
python3 -I -B .github/scripts/delivery_report.py play release-state.json
```

- CI 입력은 저장소별 `repo, run_id, attempts[]` 객체의 배열이다. 시도마다
  `run_attempt, run_started_at, head_sha, conclusion, total_count, jobs[]`를 포함한다.
  각 작업은 `id, name, conclusion, started_at, completed_at, steps`를 갖는다.
  steps는 순서대로 `[number, started_at, completed_at, conclusion]`을 담은 배열이다.
  첫 시도부터 누락 없이 수집하고 모든 시각에 시간대를 붙인다.
- 앞선 시도와 이름·시각·결과·단계가 일치하고 이번 시도 전에 끝난 작업만 중복에서 제외한다.
  `job_seconds`는 병렬 작업을 합산한 관찰값이다. 대기 시간·청구액·절감액은 별도 확인한다.
- GitHub Release, 서명 확인, 매핑 전송과 Play 상태를 각각 기록한다.
  Play 입력은 `target`에 package, track, versionCode(정수)를 지정한다. 증거가 없으면 이 필드만 준다.
  이미 확인된 같은 관측 시점의 자료가 있으면 `asOf`(시간대 포함), `summary`, `trackSnapshot`을 추가한다.
  summary는 releases의 단일 ReleaseSummary로, trackSnapshot은 확정된 트랙의 releases를 담는다.
  두 객체에 package, track, observedAt을 붙이고, 반영이 확인된 스냅샷에만 committed를 true로 둔다.
  원본 관측 시각을 인위적으로 맞추지 않는다. 편집 중인 내용은 증거로 쓰지 않는다.
- [PUBLISHED](https://developers.google.com/android-publisher/api-ref/rest/v3/applications.tracks.releases)만으로
  전면 배포를 보고하지 않는다. 해당 버전의 확정된 [트랙 상태](https://developers.google.com/android-publisher/api-ref/rest/v3/edits.tracks)가
  completed일 때만 해당 관측 시점의 TRACK_COMPLETED로 기록한다. 사용자 전체의 설치나 현재 상태를 보장하지 않는다.
- 종료값 0은 CI 집계 성공 또는 해당 트랙 완료 확인, 2는 입력 오류, 3은 배포 완료 미확인이다.
  이 보고서는 수동 점검에만 사용한다. 기존 검사와 배포 절차는 유지한다.
