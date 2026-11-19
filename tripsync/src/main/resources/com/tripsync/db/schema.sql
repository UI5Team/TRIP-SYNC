PRAGMA foreign_keys = ON;

-- 서버 DB 의 테이블 정의. 서버(ServerMain)가 시작할 때 자동으로 적용된다.
-- 예전 버전이 만든 DB 파일에 없는 열(login_id, created_by 등)은 Database.migrate() 가 덧붙인다.

CREATE TABLE IF NOT EXISTS app_user (
    user_id       INTEGER PRIMARY KEY AUTOINCREMENT,
    login_id      TEXT,
    display_name  TEXT    NOT NULL UNIQUE,
    password_hash TEXT,
    password_salt TEXT,
    created_at    TEXT    NOT NULL
);

-- 로그인 토큰. 원문은 앱만 갖고 있고 서버에는 SHA-256 해시만 저장한다.
CREATE TABLE IF NOT EXISTS login_token (
    token_hash TEXT    PRIMARY KEY,
    user_id    INTEGER NOT NULL REFERENCES app_user(user_id) ON DELETE CASCADE,
    created_at TEXT    NOT NULL,
    expires_at TEXT    NOT NULL
);

-- 알림함 (상단 종). 친구 요청 · 수락, 모임 초대, 친구가 바꾼 일정 등. 사람마다 최근 100개.
CREATE TABLE IF NOT EXISTS notice (
    notice_id  INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id    INTEGER NOT NULL REFERENCES app_user(user_id) ON DELETE CASCADE,
    kind       TEXT    NOT NULL,
    message    TEXT    NOT NULL,
    group_id   INTEGER NOT NULL DEFAULT 0,
    trip_id    INTEGER NOT NULL DEFAULT 0,
    created_at TEXT    NOT NULL,
    is_read    INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_notice_user ON notice (user_id, notice_id);

CREATE TABLE IF NOT EXISTS app_setting (
    setting_key   TEXT PRIMARY KEY,
    setting_value TEXT
);

-- 친구 관계. 요청한 사람 → 받은 사람 한 줄. 수락하면 status 가 ACCEPTED 가 된다.
CREATE TABLE IF NOT EXISTS friendship (
    requester_id INTEGER NOT NULL REFERENCES app_user(user_id) ON DELETE CASCADE,
    addressee_id INTEGER NOT NULL REFERENCES app_user(user_id) ON DELETE CASCADE,
    status       TEXT    NOT NULL,
    created_at   TEXT    NOT NULL,
    PRIMARY KEY (requester_id, addressee_id)
);

CREATE TABLE IF NOT EXISTS travel_group (
    group_id    INTEGER PRIMARY KEY AUTOINCREMENT,
    group_name  TEXT    NOT NULL,
    invite_code TEXT    NOT NULL UNIQUE,
    created_at  TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS group_member (
    group_id  INTEGER NOT NULL REFERENCES travel_group(group_id) ON DELETE CASCADE,
    user_id   INTEGER NOT NULL REFERENCES app_user(user_id)      ON DELETE CASCADE,
    joined_at TEXT    NOT NULL,
    PRIMARY KEY (group_id, user_id)
);

CREATE TABLE IF NOT EXISTS trip (
    trip_id    INTEGER PRIMARY KEY AUTOINCREMENT,
    group_id   INTEGER NOT NULL REFERENCES travel_group(group_id) ON DELETE CASCADE,
    title      TEXT    NOT NULL,
    start_date TEXT    NOT NULL,
    end_date   TEXT    NOT NULL,
    created_at TEXT    NOT NULL,
    updated_at TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_trip_group ON trip(group_id);

CREATE TABLE IF NOT EXISTS schedule_item (
    schedule_id  INTEGER PRIMARY KEY AUTOINCREMENT,
    trip_id      INTEGER NOT NULL REFERENCES trip(trip_id) ON DELETE CASCADE,
    visit_date   TEXT    NOT NULL,
    start_time   TEXT,
    place_name   TEXT    NOT NULL,
    category     TEXT,
    memo         TEXT,
    lat          REAL,
    lng          REAL,
    created_by   INTEGER REFERENCES app_user(user_id) ON DELETE SET NULL,
    created_at   TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_schedule_trip_date ON schedule_item(trip_id, visit_date);

CREATE TABLE IF NOT EXISTS wishlist_item (
    item_id    INTEGER PRIMARY KEY AUTOINCREMENT,
    trip_id    INTEGER NOT NULL REFERENCES trip(trip_id) ON DELETE CASCADE,
    place_name TEXT    NOT NULL,
    note       TEXT,
    category   TEXT,
    lat        REAL,
    lng        REAL,
    created_by INTEGER REFERENCES app_user(user_id) ON DELETE SET NULL,
    created_at TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_wishlist_trip ON wishlist_item(trip_id);
