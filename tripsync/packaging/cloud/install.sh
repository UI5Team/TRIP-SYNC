#!/usr/bin/env bash
# TripSync 서버를 우분투(Ubuntu 22.04 / 24.04) 클라우드 서버에 설치하고 서비스로 등록한다.
# 서버를 다시 켜도 자동으로 시작되고, 멈추면 3초 뒤 다시 켜진다.
#
#   사용법 (클라우드 서버의 터미널에서):
#     git clone https://github.com/UI5Team/TRIP-SYNC.git
#     sudo bash TRIP-SYNC/tripsync/packaging/cloud/install.sh          # 443 포트 (권장)
#     sudo bash TRIP-SYNC/tripsync/packaging/cloud/install.sh 7070     # 다른 포트
#
#   업데이트: git -C TRIP-SYNC pull 후 같은 명령을 다시 실행한다 (데이터 · 인증서는 그대로).
#
# 설치 위치
#   프로그램 /opt/tripsync/tripsync-server.jar
#   데이터   /var/lib/tripsync (tripsync-server.db, 인증서 tripsync-server.p12, backups/)
#   로그     journalctl -u tripsync -f
set -euo pipefail

PORT="${1:-443}"
TRIPSYNC_DIR="$(cd "$(dirname "$0")/../.." && pwd)"    # 저장소의 tripsync 폴더
APP_DIR=/opt/tripsync
DATA_DIR=/var/lib/tripsync
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

if [ "$(id -u)" -ne 0 ]; then
    echo "sudo 로 실행해 주세요: sudo bash $0 $PORT" >&2
    exit 1
fi

echo "== 1/5 Java 17 설치"
apt-get update -y -q
apt-get install -y -q openjdk-17-jdk-headless curl ca-certificates

echo "== 2/5 라이브러리 내려받기 (Maven Central, SHA-256 확인)"
mkdir -p "$BUILD_DIR/lib"
fetch() {   # 경로 파일 SHA-256
    curl -fsSL -o "$BUILD_DIR/lib/$2" "https://repo1.maven.org/maven2/$1/$2"
    echo "$3  $BUILD_DIR/lib/$2" | sha256sum -c --quiet -
}
fetch org/xerial/sqlite-jdbc/3.45.3.0 sqlite-jdbc-3.45.3.0.jar cd55db695548e9b1ba38070109f809052e9ed377256f6218b9e4cd4ee603ab55
fetch org/slf4j/slf4j-api/2.0.13       slf4j-api-2.0.13.jar      e7c2a48e8515ba1f49fa637d57b4e2f590b3f5bd97407ac699c3aa5efb1204a9
fetch org/slf4j/slf4j-nop/2.0.13       slf4j-nop-2.0.13.jar      8962a107b4a8bdf80b6c17e470cd3614ad3329643833ff5cf0c60c7dce9deaac
fetch com/google/code/gson/gson/2.15.0  gson-2.15.0.jar           96d3dd843dc2911de01cdabcd50064cb9e860353102a0a78c96fd833d396fc7d

echo "== 3/5 서버 컴파일 · 실행 파일 만들기"
SRC="$TRIPSYNC_DIR/src/main/java"
mkdir -p "$BUILD_DIR/classes/com/tripsync/db"
find "$SRC/com/tripsync/server" "$SRC/com/tripsync/net" "$SRC/com/tripsync/model" "$SRC/com/tripsync/util" \
     -name '*.java' > "$BUILD_DIR/sources.txt"
echo "$SRC/com/tripsync/data/DataAccessException.java" >> "$BUILD_DIR/sources.txt"
CP="$BUILD_DIR/lib/sqlite-jdbc-3.45.3.0.jar:$BUILD_DIR/lib/slf4j-api-2.0.13.jar:$BUILD_DIR/lib/slf4j-nop-2.0.13.jar:$BUILD_DIR/lib/gson-2.15.0.jar"
javac -encoding UTF-8 --release 17 -cp "$CP" -d "$BUILD_DIR/classes" @"$BUILD_DIR/sources.txt"
cp "$TRIPSYNC_DIR/src/main/resources/com/tripsync/db/schema.sql" "$BUILD_DIR/classes/com/tripsync/db/"
(
    cd "$BUILD_DIR/classes"
    for jar in "$BUILD_DIR"/lib/*.jar; do jar xf "$jar"; done
    rm -f META-INF/MANIFEST.MF module-info.class META-INF/*.SF META-INF/*.RSA META-INF/*.DSA META-INF/*.EC
    find META-INF/versions -name module-info.class -delete 2>/dev/null || true
)
mkdir -p "$APP_DIR"
jar --create --file "$APP_DIR/tripsync-server.jar" --main-class com.tripsync.server.ServerMain -C "$BUILD_DIR/classes" .

echo "== 4/5 서비스 계정 · 데이터 폴더"
id tripsync >/dev/null 2>&1 || useradd --system --home-dir "$DATA_DIR" --shell /usr/sbin/nologin tripsync
mkdir -p "$DATA_DIR"
chown -R tripsync:tripsync "$DATA_DIR"
chmod 700 "$DATA_DIR"

echo "== 5/5 서비스 등록 (포트 $PORT)"
cat > /etc/systemd/system/tripsync.service <<EOF
[Unit]
Description=TripSync server (Java TCP + TLS, SQLite)
After=network-online.target
Wants=network-online.target

[Service]
User=tripsync
Group=tripsync
WorkingDirectory=$DATA_DIR
# 알림 시각 등이 한국 시간으로 남도록 서버 시간대를 서울로 둔다.
ExecStart=/usr/bin/java -Xmx256m -Duser.timezone=Asia/Seoul -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar $APP_DIR/tripsync-server.jar --port $PORT --db $DATA_DIR/tripsync-server.db
# 1024 아래 포트(443)를 root 없이 열 수 있게 한다.
AmbientCapabilities=CAP_NET_BIND_SERVICE
NoNewPrivileges=true
Restart=on-failure
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable tripsync >/dev/null
systemctl restart tripsync
sleep 4
systemctl --no-pager --lines=0 status tripsync || true
echo
journalctl -u tripsync --no-pager -n 30 | sed -n '/TripSync 서버 실행 중/,/=====/p'
echo
echo "설치 끝. 클라우드 방화벽에서 TCP $PORT 를 열어 두었는지 확인하세요."
echo "앱의 서버 주소: <이 서버의 공인 IP>:$PORT"
