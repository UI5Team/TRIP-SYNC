# TripSync

[![tests](https://github.com/UI5Team/TRIP-SYNC/actions/workflows/tests.yml/badge.svg)](https://github.com/UI5Team/TRIP-SYNC/actions/workflows/tests.yml)

지능형 UI/UX 프로그래밍 5조 프로젝트

친구들과 모임을 만들어 여행 일정을 같이 짜는 데스크톱 앱입니다.
JavaFX로 만든 앱과 자바 소켓 서버로 되어 있고, 같은 서버에 접속한 사람끼리 일정이 실시간으로 공유됩니다.

## 주요 기능

- 회원가입, 로그인 (로그인 상태 유지)
- 모임 만들기, 초대 코드로 참여
- 여행 만들기 (기간을 고르면 몇 박 며칠인지 자동 계산)
- 캘린더(일/주/월)와 타임라인으로 일정 관리
- 지도에서 장소를 검색해 위치 지정
- 실제 길을 따라 그린 이동 경로와 이동 시간 (가까우면 도보, 멀면 차량)
- 동선 재생: 하루 동선을 따라 점이 장소를 차례로 방문하는 애니메이션
- 공동 위시리스트, 룰렛으로 갈 곳 정하기
- 친구 추가, 친구를 모임에 바로 초대
- 실시간 공유와 알림함 (친구가 일정을 바꾸면 내 화면에도 바로 반영)
- 날짜별 날씨 예보
- 내보내기: PDF 일정표, 캘린더 파일(.ics), 공유용 여행 카드 이미지
- 다크 모드
- 설정: 이름/비밀번호 변경, 서버 주소, 로그아웃, 회원 탈퇴

## 구조

```
[앱] ──┐
[앱] ──┼── TCP (TLS 암호화) ──> [자바 소켓 서버] ──> SQLite
[앱] ──┘
```

- 계정, 모임, 여행, 일정 등 모든 데이터는 서버 DB에 저장합니다.
- 누가 일정을 바꾸면 서버가 같은 모임 사람들에게 알림을 보내고, 앱은 받은 알림으로 화면을 새로 고칩니다.
- 지도, 길찾기, 날씨는 앱이 외부 API에 직접 요청하고, 장소 검색은 서버를 거쳐서 요청합니다.
- 비밀번호는 해시로만 저장합니다.

## 사용 기술

| 분류 | 사용한 것 |
|---|---|
| 언어, 빌드 | Java 17, Maven |
| 화면 | JavaFX 21 (FXML, CSS) |
| 서버 | Java ServerSocket, SQLite (sqlite-jdbc) |
| 지도 | OpenStreetMap 타일을 Canvas에 직접 그림 |
| 외부 API | Nominatim (장소 검색), OSRM (길찾기), Open-Meteo (날씨) |
| 라이브러리 | Gson, OpenPDF, biweekly, Ikonli, JNA |
| 테스트 | JUnit, GitHub Actions |
| 배포 | jlink, jpackage |
| 글꼴 | Pretendard (SIL OFL) |

지도 데이터는 © OpenStreetMap contributors, 날씨 데이터는 Open-Meteo 것을 사용합니다.

## 실행 방법

준비물: JDK 17 이상, Maven (IntelliJ에 들어 있는 Maven도 됩니다)

### 서버

- IntelliJ: `src/main/java/com/tripsync/server/ServerMain.java` 실행
- 터미널: `mvn compile exec:java`

기본 포트는 7070이고, 데이터는 `사용자 폴더\TripSyncServer`에 저장됩니다.

### 앱

- IntelliJ: `src/main/java/com/tripsync/Launcher.java` 실행
- 터미널: `mvn clean javafx:run`

앱은 기본으로 팀 서버 주소에 접속합니다. 직접 켠 서버에 붙으려면 로그인 화면 아래 서버 `변경`을 눌러
주소와 포트를 넣습니다. 서버와 같은 PC라면 `localhost`, `7070`입니다.

`TripSyncApp`을 바로 실행하면 JavaFX 런타임 오류가 날 수 있어서 `Launcher`로 실행합니다.

### 테스트

```
mvn test
```

GitHub에 올릴 때마다 Actions에서도 같은 테스트가 돌아갑니다.

### exe 만들기

```
powershell -ExecutionPolicy Bypass -File packaging\build-app.ps1
```

`packaging\dist\TripSync-1.0.0-windows.zip`이 만들어집니다. 압축을 풀고 `TripSync.exe`를 실행하면
자바를 설치하지 않아도 됩니다. 서버는 같은 폴더의 `TripSync-Server.exe`로 켤 수 있습니다.

### 다른 네트워크에서 접속하기

서버 PC에 Tailscale을 설치하고 로그인한 뒤 아래를 실행하면 외부에서 접속할 수 있는 주소가 나옵니다.

```
powershell -ExecutionPolicy Bypass -File packaging\funnel\start-server-funnel.ps1
```

앱에서는 그 주소와 포트 443을 넣으면 됩니다. 학교 와이파이에서는 Tailscale 연결이 막히므로 그때는 서버 PC를 휴대폰 핫스팟에 연결합니다.

## 폴더 구조

```
src/main/java/com/tripsync/
├── TripSyncApp.java, Launcher.java   앱 시작
├── controller/   화면별 컨트롤러
├── nav/          화면 이동, 로그인 세션
├── model/        데이터 클래스
├── data/         서버 요청, 날씨, 경로
├── client/       서버 연결
├── net/          앱과 서버가 주고받는 메시지
├── server/       소켓 서버, DB
├── export/       PDF, 캘린더 파일, 이미지 내보내기
├── ui/           지도, 룰렛, 공통 컴포넌트
└── util/         초대 코드, 비밀번호 해시 등

src/main/resources/com/tripsync/
├── view/         FXML 화면
├── css/          app.css, dark.css
└── db/           schema.sql

src/test/java/    단위 테스트
packaging/        exe 만들기, Tailscale 실행 스크립트
```

## 데이터 저장 위치

- 서버 DB: `사용자 폴더\TripSyncServer\tripsync-server.db` (같은 폴더 `backups`에 자동 백업)
- 앱 설정, 지도 캐시: `사용자 폴더\TripSync`

## 개발 과정

1. 프로젝트 기본 구조, 화면 이동
2. 모임 만들기, 참여
3. 여행 만들기, 목록
4. 캘린더, 타임라인 화면
5. 위시리스트, 지도 패널 (중간 발표)
6. 일정 저장, 버그 수정, 다크 모드
7. 로그인, 회원가입
8. 소켓 서버, 친구, 설정, 실시간 공유
9. 실제 지도, 장소 검색
10. 전체 점검 (자동 재연결, 알림 등)
11. 날씨, PDF/캘린더 내보내기, 단위 테스트
12. 실제 이동 경로, 자동 테스트, exe 배포
13. 동선 재생, 룰렛, 여행 카드
14. 다크 모드 수정, 회원 탈퇴

## 하지 못한 것

- 모바일, 웹 버전
- 여러 사람이 같은 일정을 동시에 고칠 때의 충돌 처리 (나중에 저장한 내용이 남음)
- 방문 순서 자동 최적화, 대중교통 경로
- 1:1 메시지, 투표
