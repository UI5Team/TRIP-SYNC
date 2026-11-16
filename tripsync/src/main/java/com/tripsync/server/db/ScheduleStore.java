package com.tripsync.server.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.tripsync.data.DataAccessException;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.ScheduleItem;

/**
 * schedule_item 테이블. 컬럼 이름은 db/schema.sql 과 반드시 같아야 한다.
 * 일정마다 추가한 사람(created_by)을 저장해, 공유된 일정에서 누가 넣었는지 보여 준다.
 */
public final class ScheduleStore {

    private static final String SELECT = """
            SELECT s.schedule_id, s.trip_id, s.visit_date, s.start_time, s.place_name,
                   s.category, s.memo, s.lat, s.lng, u.display_name AS author_name
            FROM   schedule_item s
            LEFT JOIN app_user u ON u.user_id = s.created_by
            """;

    /** 시간 미정(NULL) 일정은 그날의 맨 아래로 보낸다. SQLite 는 기본적으로 NULL 을 맨 위에 둔다. */
    private static final String ORDER =
            " ORDER BY s.visit_date, s.start_time IS NULL, s.start_time, s.schedule_id";

    private ScheduleStore() {
    }

    public static List<ScheduleItem> findAllByTrip(long tripId) {
        try (PreparedStatement ps = Database.connection().prepareStatement(SELECT + " WHERE s.trip_id = ?" + ORDER)) {
            ps.setLong(1, tripId);
            return readAll(ps);
        } catch (SQLException e) {
            throw new DataAccessException("일정 목록을 불러오지 못했습니다.", e);
        }
    }

    public static List<ScheduleItem> findByTripAndDate(long tripId, LocalDate date) {
        String sql = SELECT + " WHERE s.trip_id = ? AND s.visit_date = ?" + ORDER;
        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, tripId);
            ps.setString(2, date.toString());
            return readAll(ps);
        } catch (SQLException e) {
            throw new DataAccessException("일정 목록을 불러오지 못했습니다.", e);
        }
    }

    public static Set<LocalDate> findDatesByTrip(long tripId) {
        String sql = "SELECT DISTINCT visit_date FROM schedule_item WHERE trip_id = ?";
        Set<LocalDate> dates = new HashSet<>();

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, tripId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    dates.add(LocalDate.parse(rs.getString(1)));
                }
            }
            return dates;
        } catch (SQLException e) {
            throw new DataAccessException("일정 날짜 목록을 불러오지 못했습니다.", e);
        }
    }

    public static Optional<ScheduleItem> findById(long scheduleId) {
        try (PreparedStatement ps = Database.connection().prepareStatement(SELECT + " WHERE s.schedule_id = ?")) {
            ps.setLong(1, scheduleId);
            List<ScheduleItem> found = readAll(ps);
            return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
        } catch (SQLException e) {
            throw new DataAccessException("일정을 불러오지 못했습니다.", e);
        }
    }

    public static ScheduleItem create(ScheduleItem item, long authorId) {
        String sql = """
                INSERT INTO schedule_item
                    (trip_id, visit_date, start_time, place_name, category, memo, lat, lng, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement ps = Database.connection()
                .prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, item.tripId());
            ps.setString(2, item.date().toString());
            ps.setString(3, item.hasTime() ? item.time().toString() : null);
            ps.setString(4, item.placeName());
            ps.setString(5, item.category().name());
            ps.setString(6, item.memo());
            setLocation(ps, 7, item.location());
            ps.setLong(9, authorId);
            ps.setString(10, LocalDateTime.now().toString());
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("일정 번호를 발급받지 못했습니다.");
                }
                long id = keys.getLong(1);
                return findById(id).orElseThrow(() -> new DataAccessException("저장한 일정을 다시 읽지 못했습니다."));
            }
        } catch (SQLException e) {
            throw new DataAccessException("일정을 저장하지 못했습니다.", e);
        }
    }

    public static void update(ScheduleItem item) {
        String sql = """
                UPDATE schedule_item
                SET visit_date = ?, start_time = ?, place_name = ?, category = ?, memo = ?, lat = ?, lng = ?
                WHERE schedule_id = ?
                """;

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, item.date().toString());
            ps.setString(2, item.hasTime() ? item.time().toString() : null);
            ps.setString(3, item.placeName());
            ps.setString(4, item.category().name());
            ps.setString(5, item.memo());
            setLocation(ps, 6, item.location());
            ps.setLong(8, item.id());

            if (ps.executeUpdate() == 0) {
                throw new DataAccessException("수정할 일정을 찾지 못했습니다. 이미 삭제되었을 수 있습니다.");
            }
        } catch (SQLException e) {
            throw new DataAccessException("일정을 수정하지 못했습니다.", e);
        }
    }

    public static void delete(long scheduleId) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("DELETE FROM schedule_item WHERE schedule_id = ?")) {
            ps.setLong(1, scheduleId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("일정을 삭제하지 못했습니다.", e);
        }
    }

    /** 위치는 lat · lng 두 열에 나눠 저장한다. 없으면 둘 다 NULL. */
    static void setLocation(PreparedStatement ps, int firstIndex, GeoPoint location) throws SQLException {
        if (location == null) {
            ps.setNull(firstIndex, Types.REAL);
            ps.setNull(firstIndex + 1, Types.REAL);
        } else {
            ps.setDouble(firstIndex, location.lat());
            ps.setDouble(firstIndex + 1, location.lng());
        }
    }

    static GeoPoint readLocation(ResultSet rs) throws SQLException {
        double lat = rs.getDouble("lat");
        boolean latNull = rs.wasNull();
        double lng = rs.getDouble("lng");
        boolean lngNull = rs.wasNull();
        return latNull || lngNull ? null : new GeoPoint(lat, lng);
    }

    private static List<ScheduleItem> readAll(PreparedStatement ps) throws SQLException {
        List<ScheduleItem> items = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String time = rs.getString("start_time");
                items.add(new ScheduleItem(
                        rs.getLong("schedule_id"),
                        rs.getLong("trip_id"),
                        LocalDate.parse(rs.getString("visit_date")),
                        time == null || time.isBlank() ? null : LocalTime.parse(time),
                        rs.getString("place_name"),
                        Category.fromName(rs.getString("category")),
                        rs.getString("memo"),
                        rs.getString("author_name"),
                        readLocation(rs)));
            }
        }
        return items;
    }
}
