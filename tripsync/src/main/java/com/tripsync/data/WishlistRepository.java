package com.tripsync.data;

import java.util.List;

import com.tripsync.client.Api;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.WishlistItem;
import com.tripsync.net.Op;

/** 공동 위시리스트. 실제 저장은 서버(server.db.WishlistStore)가 한다. */
public final class WishlistRepository {

    private WishlistRepository() {
    }

    public static List<WishlistItem> findAllByTrip(long tripId) {
        return Api.call(Op.WISH_LIST, tripId);
    }

    public static boolean exists(long tripId, String placeName) {
        return Boolean.TRUE.equals(Api.call(Op.WISH_EXISTS, tripId, placeName));
    }

    /** location 은 선택 (null 이면 지도에 표시되지 않는다). */
    public static WishlistItem create(long tripId, String placeName, Category category, String note,
                                      GeoPoint location) {
        return Api.call(Op.WISH_CREATE, tripId, placeName, category, note, location);
    }

    public static void delete(long itemId) {
        Api.call(Op.WISH_DELETE, itemId);
    }
}
