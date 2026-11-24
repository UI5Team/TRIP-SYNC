package com.tripsync.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.lowagie.text.pdf.PRStream;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfObject;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.tripsync.model.Category;
import com.tripsync.model.GeoPoint;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.Trip;
import com.tripsync.model.WishlistItem;

import biweekly.Biweekly;
import biweekly.ICalendar;
import biweekly.component.VEvent;

/** PDF 일정표 (OpenPDF) · 캘린더 파일 (biweekly) 내보내기. 만든 파일을 다시 읽어 내용을 확인한다. */
class ExportTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 20);
    private static final Trip TRIP = new Trip(7, 1, "오사카 3박 4일", DAY1, DAY1.plusDays(3), LocalDateTime.now(), 3);
    private static final List<ScheduleItem> ITEMS = List.of(
            new ScheduleItem(11, 7, DAY1, LocalTime.of(9, 0), "간사이공항 도착", Category.MOVE, "제1터미널",
                    "김민지", new GeoPoint(34.4347, 135.2440)),
            new ScheduleItem(12, 7, DAY1, null, "자유 시간", Category.ETC, "", "이서준", null),
            new ScheduleItem(13, 7, DAY1.plusDays(1), LocalTime.of(15, 0), "오사카성 관광", Category.SIGHT,
                    "천수각 전망대", "김민지", new GeoPoint(34.6873, 135.5259)));
    private static final List<WishlistItem> WISHES = List.of(
            new WishlistItem(21, 7, "도톤보리", Category.FOOD, "글리코 간판 앞", "이서준", new GeoPoint(34.6687, 135.5013)));

    @Test
    void pdfItineraryHasKoreanTextAndEveryDay() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ItineraryPdf.write(TRIP, "오사카 여행 모임", ITEMS, WISHES, out);
        byte[] pdf = out.toByteArray();
        assertTrue(new String(pdf, 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"), "PDF 파일 머리말");

        PdfReader reader = new PdfReader(pdf);
        StringBuilder text = new StringBuilder();
        for (int page = 1; page <= reader.getNumberOfPages(); page++) {
            text.append(new PdfTextExtractor(reader).getTextFromPage(page));
        }
        reader.close();
        String all = text.toString();
        assertTrue(all.contains("오사카 3박 4일"), "제목 (한글 글꼴이 들어가야 읽힌다)");
        assertTrue(all.contains("간사이공항 도착"));
        assertTrue(all.contains("4일차"), "여행 기간의 모든 날");
        assertTrue(all.contains("일정이 없습니다"), "일정 없는 날도 표시");
        assertTrue(all.contains("도톤보리"), "위시리스트");
    }

    /**
     * 괄호 · 물결표 · 따옴표가 PDF 에서 빈칸이던 문제: OpenPDF 는 글리프 번호(GID)를 적고 뷰어는 CID 로 읽는다.
     * Pretendard 원본은 일부 글자의 GID 와 CID 가 달라서, PDF 에 넣는 사본은 CID = GID 로 맞춘다.
     */
    @Test
    void embeddedFontUsesGlyphNumbersAsCids() throws Exception {
        byte[] original;
        try (InputStream in = ItineraryPdf.class.getResourceAsStream("/com/tripsync/font/Pretendard-Medium.otf")) {
            original = in.readAllBytes();
        }
        int cff = CffCharset.cffTableOffset(original);
        assertTrue(cff > 0, "OTF 안에 CFF 표");
        assertFalse(CffCharset.isIdentity(original, cff), "원본은 GID 와 CID 가 다른 글자가 있다 (고칠 이유)");

        byte[] fixed = CffCharset.withIdentityCids(original);
        assertTrue(CffCharset.isIdentity(fixed, cff));
        assertEquals(original.length, fixed.length, "제자리에서 고쳐 다른 위치는 그대로");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ItineraryPdf.write(TRIP, "오사카 여행 모임", ITEMS, WISHES, out);
        PdfReader reader = new PdfReader(out.toByteArray());
        PdfName cidFontType0C = new PdfName("CIDFontType0C");
        int fonts = 0;
        for (int i = 1; i < reader.getXrefSize(); i++) {
            PdfObject object = reader.getPdfObject(i);
            if (object instanceof PRStream stream && cidFontType0C.equals(stream.get(PdfName.SUBTYPE))) {
                assertTrue(CffCharset.isIdentity(PdfReader.getStreamBytes(stream), 0), "PDF 에 들어간 글꼴도 CID = GID");
                fonts++;
            }
        }
        reader.close();
        assertEquals(2, fonts, "보통 · 굵은 글꼴 두 개");
    }

    @Test
    void calendarFileHasTimedAndAllDayEvents() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertDoesNotThrowIo(() -> CalendarExport.write(TRIP, ITEMS, ZoneId.of("Asia/Seoul"), out));
        String ics = out.toString(StandardCharsets.UTF_8);
        assertTrue(ics.startsWith("BEGIN:VCALENDAR"));

        ICalendar parsed = Biweekly.parse(ics).first();
        assertNotNull(parsed, "다른 프로그램이 읽을 수 있는 표준 파일");
        assertEquals(3, parsed.getEvents().size());

        VEvent airport = event(parsed, "간사이공항 도착");
        assertTrue(airport.getDateStart().getValue().hasTime(), "시간이 있는 일정");
        assertEquals(34.4347, airport.getGeo().getLatitude(), 1e-6, "위치(GEO)");

        VEvent free = event(parsed, "자유 시간");
        assertTrue(!free.getDateStart().getValue().hasTime(), "시간이 없으면 하루 종일 일정");
        assertNull(free.getGeo());
    }

    private static VEvent event(ICalendar calendar, String summary) {
        return calendar.getEvents().stream()
                .filter(e -> summary.equals(e.getSummary().getValue()))
                .findFirst().orElseThrow();
    }

    private interface IoAction {
        void run() throws java.io.IOException;
    }

    private static void assertDoesNotThrowIo(IoAction action) {
        try {
            action.run();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }
}
