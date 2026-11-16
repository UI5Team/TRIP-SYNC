package com.tripsync.data;

import java.util.List;

import com.tripsync.client.Api;
import com.tripsync.net.Messages.Place;
import com.tripsync.net.Op;

/**
 * 장소 이름으로 좌표 찾기. 서버가 OpenStreetMap(Nominatim)에 대신 물어보고 결과를 캐시한다.
 * 외부 서비스를 기다리므로 1~2초 걸릴 수 있어, 화면에서는 백그라운드 스레드에서 부른다.
 */
public final class PlaceRepository {

    private PlaceRepository() {
    }

    public static List<Place> search(String query) {
        return Api.call(Op.PLACE_SEARCH, query);
    }
}
