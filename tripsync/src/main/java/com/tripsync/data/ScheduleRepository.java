package com.tripsync.data;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.tripsync.model.Category;
import com.tripsync.model.ScheduleItem;

/**
 * schedule_item 테이블 저장소. 컬럼 이름은 db/schema.sql 과 반드시 같아야 한다.
 */
public final class ScheduleRepository {

    private static final String COLUMNS =
            "schedule_id, trip_id, visit_date, start_time, place_name, category, memo";

    /** 시간 미정(NULL) 일정은 그날의 맨 아래로 보낸다. SQLite 는 기본적으로 NULL 을 맨 위에 둔다. */
    private static final String ORDER = "ORDER BY visit_date, start_time IS NULL, start_time, schedule_id";

    private ScheduleRepository() {
    }

    public static List<ScheduleItem> findAllByTrip(long tripId) {
        String sql = "SELECT " + COLUMNS + " FROM schedule_item WHERE trip_id = ? " + ORDER;

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, tripId);
            return readAll(ps);
        } catch (SQLException e) {
            throw new DataAccessException("일정 목록을 불러오지 못했습니다.", e);
        }
    }

    public static List<ScheduleItem> findByTripAndDate(long tripId, LocalDate date) {
        String sql = "SELECT " + COLUMNS + " FROM schedule_item WHERE trip_id = ? AND visit_date = ? " + ORDER;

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
        String sql = "SELECT " + COLUMNS + " FROM schedule_item WHERE schedule_id = ?";

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, scheduleId);
            List<ScheduleItem> found = readAll(ps);
            return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
        } catch (SQLException e) {
            throw new DataAccessException("일정 항목을 불러오지 못했습니다.", e);
        }
    }

    public static ScheduleItem create(ScheduleItem item) {
        String sql = """
                INSERT INTO schedule_item
                    (trip_id, visit_date, start_time, place_name, category, memo, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement ps = Database.connection()
                .prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, item.tripId());
            ps.setString(2, item.date().toString());
            ps.setString(3, item.hasTime() ? item.time().toString() : null);
            ps.setString(4, item.placeName());
            ps.setString(5, item.category().name());
            ps.setString(6, item.memo());
            ps.setString(7, LocalDateTime.now().toString());
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("일정 번호를 발급받지 못했습니다.");
                }
                return item.withId(keys.getLong(1));
            }
        } catch (SQLException e) {
            throw new DataAccessException("일정을 저장하지 못했습니다.", e);
        }
    }

    public static void update(ScheduleItem item) {
        String sql = """
                UPDATE schedule_item
                SET visit_date = ?, start_time = ?, place_name = ?, category = ?, memo = ?
                WHERE schedule_id = ?
                """;

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setString(1, item.date().toString());
            ps.setString(2, item.hasTime() ? item.time().toString() : null);
            ps.setString(3, item.placeName());
            ps.setString(4, item.category().name());
            ps.setString(5, item.memo());
            ps.setLong(6, item.id());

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

    private static List<ScheduleItem> readAll(PreparedStatement ps) throws SQLException {
        List<ScheduleItem> items = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                items.add(mapRow(rs));
            }
        }
        return items;
    }

    private static ScheduleItem mapRow(ResultSet rs) throws SQLException {
        String time = rs.getString("start_time");
        return new ScheduleItem(
                rs.getLong("schedule_id"),
                rs.getLong("trip_id"),
                LocalDate.parse(rs.getString("visit_date")),
                time == null || time.isBlank() ? null : LocalTime.parse(time),
                rs.getString("place_name"),
                Category.fromName(rs.getString("category")),
                rs.getString("memo"));
    }
}
