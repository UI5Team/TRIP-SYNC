package com.tripsync.data;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.tripsync.model.Category;
import com.tripsync.model.WishlistItem;

/**
 * wishlist_item 테이블 저장소. 컬럼 이름은 db/schema.sql 과 반드시 같아야 한다.
 */
public final class WishlistRepository {

    private WishlistRepository() {
    }

    /** 추가한 순서대로 돌려준다. */
    public static List<WishlistItem> findAllByTrip(long tripId) {
        String sql = """
                SELECT item_id, trip_id, place_name, category, note
                FROM wishlist_item
                WHERE trip_id = ?
                ORDER BY item_id
                """;

        List<WishlistItem> items = new ArrayList<>();

        try (PreparedStatement ps = Database.connection().prepareStatement(sql)) {
            ps.setLong(1, tripId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(new WishlistItem(
                            rs.getLong("item_id"),
                            rs.getLong("trip_id"),
                            rs.getString("place_name"),
                            Category.fromName(rs.getString("category")),
                            rs.getString("note")));
                }
            }
            return items;
        } catch (SQLException e) {
            throw new DataAccessException("위시리스트를 불러오지 못했습니다.", e);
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

    public static WishlistItem create(long tripId, String placeName, Category category, String note) {
        String sql = """
                INSERT INTO wishlist_item (trip_id, place_name, note, category, created_at)
                VALUES (?, ?, ?, ?, ?)
                """;

        try (PreparedStatement ps = Database.connection()
                .prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, tripId);
            ps.setString(2, placeName);
            ps.setString(3, note);
            ps.setString(4, category.name());
            ps.setString(5, LocalDateTime.now().toString());
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("위시리스트 번호를 발급받지 못했습니다.");
                }
                return new WishlistItem(keys.getLong(1), tripId, placeName, category, note);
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
}
