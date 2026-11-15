package com.tripsync.data;

import java.time.LocalDate;

import com.tripsync.client.Api;
import com.tripsync.net.Op;

/** 발표 시연용 샘플 데이터. 서버(server.db.Samples)가 만들어 저장한다. */
public final class SampleData {

    private SampleData() {
    }

    public static void fillDay(long tripId, LocalDate date) {
        Api.call(Op.SAMPLE_FILL_DAY, tripId, date);
    }

    public static void fillWishes(long tripId) {
        Api.call(Op.SAMPLE_FILL_WISHES, tripId);
    }
}
