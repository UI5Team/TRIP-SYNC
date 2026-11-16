package com.tripsync.server.db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.tripsync.data.DataAccessException;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.WishlistItem;

/**
 * wishlist_item 테이블. 컬럼 이름은 db/schema.sql 과 반드시 같아야 한다.
 */
public final class WishlistStore {

    private static final String SELECT = """
            SELECT w.item_id, w.trip_id, w.place_name, w.category, w.note, w.lat, w.lng,
                   u.display_name AS author_name
            FROM   wishlist_item w
            LEFT JOIN app_user u ON u.user_id = w.created_by
            """;

    private WishlistStore() {
    }

    /** 추가한 순서대로 돌려준다. */
    public static List<WishlistItem> findAllByTrip(long tripId) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement(SELECT + " WHERE w.trip_id = ? ORDER BY w.item_id")) {
            ps.setLong(1, tripId);
            return readAll(ps);
        } catch (SQLException e) {
            throw new DataAccessException("위시리스트를 불러오지 못했습니다.", e);
        }
    }

    public static Optional<WishlistItem> findById(long itemId) {
        try (PreparedStatement ps = Database.connection().prepareStatement(SELECT + " WHERE w.item_id = ?")) {
            ps.setLong(1, itemId);
            List<WishlistItem> found = readAll(ps);
            return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
        } catch (SQLException e) {
            throw new DataAccessException("후보 장소를 불러오지 못했습니다.", e);
        }
    }

    /** 같은 여행에 이름이 같은 후보가 있는지 확인한다. 영문 대소문자는 구분하지 않는다. */
    public static boolean exists(long tripId, String placeName) {
        String sql = "SELECT 1 FROM wishlist_item WHERE trip_id = ? AND place_name = ? COLLATE NOCASE";

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, tripId);
            ps.setString(2, placeName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DataAccessException("위시리스트를 확인하지 못했습니다.", e);
        }
    }

    public static WishlistItem create(long tripId, String placeName, Category category, String note,
                                      GeoPoint location, long authorId) {
        String sql = """
                INSERT INTO wishlist_item (trip_id, place_name, note, category, lat, lng, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement ps = Database.connection()
                .prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, tripId);
            ps.setString(2, placeName);
            ps.setString(3, note);
            ps.setString(4, category.name());
            ScheduleStore.setLocation(ps, 5, location);
            ps.setLong(7, authorId);
            ps.setString(8, LocalDateTime.now().toString());
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("위시리스트 번호를 발급받지 못했습니다.");
                }
                return findById(keys.getLong(1))
                        .orElseThrow(() -> new DataAccessException("저장한 후보 장소를 다시 읽지 못했습니다."));
            }
        } catch (SQLException e) {
            throw new DataAccessException("후보 장소를 저장하지 못했습니다.", e);
        }
    }

    public static void delete(long itemId) {
        try (PreparedStatement ps = Database.connection()
                .prepareStatement("DELETE FROM wishlist_item WHERE item_id = ?")) {
            ps.setLong(1, itemId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("후보 장소를 삭제하지 못했습니다.", e);
        }
    }

    private static List<WishlistItem> readAll(PreparedStatement ps) throws SQLException {
        List<WishlistItem> items = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                items.add(new WishlistItem(
                        rs.getLong("item_id"),
                        rs.getLong("trip_id"),
                        rs.getString("place_name"),
                        Category.fromName(rs.getString("category")),
                        rs.getString("note"),
                        rs.getString("author_name"),
                        ScheduleStore.readLocation(rs)));
            }
        }
        return items;
    }
}
