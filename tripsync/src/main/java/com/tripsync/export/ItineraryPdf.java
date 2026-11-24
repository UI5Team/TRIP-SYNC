package com.tripsync.export;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.tripsync.model.ScheduleItem;
import com.tripsync.model.Trip;
import com.tripsync.model.WishlistItem;
import com.tripsync.util.Dates;

/**
 * 여행 일정표 PDF. OpenPDF 라이브러리로 만든다 (A4, 날짜별 일정 표 + 공동 위시리스트).
 * 한글은 앱에 들어 있는 Pretendard 글꼴을 PDF 에 넣어서(필요한 글자만) 어느 PC 에서 열어도 똑같이 보인다.
 */
public final class ItineraryPdf {

    private static final Color INK = new Color(0x1B, 0x25, 0x38);
    private static final Color SOFT = new Color(0x47, 0x55, 0x69);
    private static final Color MUTED = new Color(0x84, 0x91, 0xA6);
    private static final Color PRIMARY = new Color(0x2F, 0x6F, 0xED);
    private static final Color HEADER_BG = new Color(0xEE, 0xF3, 0xFC);
    private static final Color LINE = new Color(0xD3, 0xDE, 0xEF);

    private ItineraryPdf() {
    }

    /**
     * @param groupName 모임 이름 (모르면 null)
     * @param items     이 여행의 모든 일정 (순서는 상관없음)
     * @param wishes    공동 위시리스트
     */
    public static void write(Trip trip, String groupName, List<ScheduleItem> items, List<WishlistItem> wishes,
                             OutputStream out) throws IOException {
        BaseFont regular = font("/com/tripsync/font/Pretendard-Medium.otf");
        BaseFont bold = font("/com/tripsync/font/Pretendard-SemiBold.otf");
        Font title = new Font(bold, 22, Font.NORMAL, INK);
        Font subtitle = new Font(regular, 10, Font.NORMAL, SOFT);
        Font dayTitle = new Font(bold, 13, Font.NORMAL, PRIMARY);
        Font cellHead = new Font(bold, 9, Font.NORMAL, SOFT);
        Font cell = new Font(regular, 10, Font.NORMAL, INK);
        Font cellBold = new Font(bold, 10, Font.NORMAL, INK);
        Font small = new Font(regular, 8.5f, Font.NORMAL, MUTED);
        Font section = new Font(bold, 15, Font.NORMAL, INK);

        Document document = new Document(PageSize.A4, 42, 42, 46, 52);
        try {
            PdfWriter writer = PdfWriter.getInstance(document, out);
            writer.setPageEvent(new Footer(small));
            document.addTitle(trip.title() + " 일정표");
            document.addCreator("TripSync (OpenPDF)");
            document.open();

            document.add(new Paragraph(trip.title(), title));
            String meta = Dates.period(trip.startDate(), trip.endDate()) + "  ·  "
                    + Dates.duration(trip.startDate(), trip.endDate())
                    + (groupName == null || groupName.isBlank() ? "" : "  ·  모임 '" + groupName + "'");
            Paragraph metaLine = new Paragraph(meta, subtitle);
            metaLine.setSpacingAfter(14);
            document.add(metaLine);

            List<ScheduleItem> sorted = new ArrayList<>(items);
            sorted.sort(Comparator.comparing(ScheduleItem::date)
                    .thenComparing(item -> item.hasTime() ? 0 : 1)
                    .thenComparing(item -> item.hasTime() ? item.time().toString() : ""));

            int dayNumber = 1;
            for (LocalDate day = trip.startDate(); !day.isAfter(trip.endDate()); day = day.plusDays(1), dayNumber++) {
                Paragraph heading = new Paragraph(dayNumber + "일차  " + Dates.full(day), dayTitle);
                heading.setSpacingBefore(10);
                heading.setSpacingAfter(5);
                document.add(heading);

                LocalDate current = day;
                List<ScheduleItem> ofDay = sorted.stream().filter(i -> i.date().equals(current)).toList();
                if (ofDay.isEmpty()) {
                    document.add(new Paragraph("일정이 없습니다.", small));
                    continue;
                }
                PdfPTable table = table(new float[] {11, 31, 11, 47});
                headerRow(table, cellHead, "시간", "장소", "분류", "메모 · 추가한 사람");
                for (ScheduleItem item : ofDay) {
                    table.addCell(cell(item.hasTime() ? Dates.time(item.time()) : "-", cellBold));
                    table.addCell(place(item.placeName(), item.hasLocation()
                            ? String.format("%.4f, %.4f", item.location().lat(), item.location().lng()) : null,
                            cell, small));
                    table.addCell(cell(item.category().label(), cell));
                    table.addCell(note(item.hasMemo() ? item.memo() : "", item.hasAuthor() ? item.authorName() + " 님이 추가" : "",
                            cell, small));
                }
                document.add(table);
            }

            Paragraph wishTitle = new Paragraph("공동 위시리스트  " + wishes.size() + "곳", section);
            wishTitle.setSpacingBefore(20);
            wishTitle.setSpacingAfter(6);
            document.add(wishTitle);
            if (wishes.isEmpty()) {
                document.add(new Paragraph("후보 장소가 없습니다.", small));
            } else {
                PdfPTable table = table(new float[] {34, 12, 54});
                headerRow(table, cellHead, "장소", "분류", "메모 · 추가한 사람");
                for (WishlistItem wish : wishes) {
                    table.addCell(place(wish.placeName(), wish.hasLocation()
                            ? String.format("%.4f, %.4f", wish.location().lat(), wish.location().lng()) : null,
                            cell, small));
                    table.addCell(cell(wish.category().label(), cell));
                    table.addCell(note(wish.hasNote() ? wish.note() : "", wish.hasAuthor() ? wish.authorName() + " 님이 추가" : "",
                            cell, small));
                }
                document.add(table);
            }
        } catch (DocumentException e) {
            throw new IOException("PDF 를 만들지 못했습니다: " + e.getMessage(), e);
        } finally {
            if (document.isOpen()) {
                document.close();
            }
        }
    }

    private static BaseFont font(String resource) throws IOException {
        try (InputStream in = ItineraryPdf.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("글꼴을 찾지 못했습니다: " + resource);
            }
            // 괄호 · 물결표 같은 글자가 PDF 에서 빈칸이 되지 않게 CID 번호를 맞춘 사본을 넣는다 (CffCharset 참고)
            byte[] bytes = CffCharset.withIdentityCids(in.readAllBytes());
            String name = resource.substring(resource.lastIndexOf('/') + 1);
            return BaseFont.createFont(name, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, bytes, null);
        } catch (DocumentException e) {
            throw new IOException("글꼴을 PDF 에 넣지 못했습니다: " + resource, e);
        }
    }

    private static PdfPTable table(float[] widths) {
        PdfPTable table = new PdfPTable(widths);
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        return table;
    }

    private static void headerRow(PdfPTable table, Font font, String... titles) {
        for (String title : titles) {
            PdfPCell cell = cell(title, font);
            cell.setBackgroundColor(HEADER_BG);
            table.addCell(cell);
        }
    }

    private static PdfPCell cell(String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(6);
        cell.setPaddingBottom(7);
        cell.setBorderColor(LINE);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        return cell;
    }

    private static PdfPCell place(String name, String coordinates, Font font, Font small) {
        Phrase phrase = new Phrase(name, font);
        if (coordinates != null) {
            phrase.add(Chunk.NEWLINE);
            phrase.add(new Chunk("위치 " + coordinates, small));
        }
        PdfPCell cell = cell("", font);
        cell.setPhrase(phrase);
        return cell;
    }

    private static PdfPCell note(String memo, String author, Font font, Font small) {
        Phrase phrase = new Phrase(memo, font);
        if (!author.isEmpty()) {
            if (!memo.isEmpty()) {
                phrase.add(Chunk.NEWLINE);
            }
            phrase.add(new Chunk(author, small));
        }
        PdfPCell cell = cell("", font);
        cell.setPhrase(phrase);
        return cell;
    }

    /** 쪽 아래: 만든 곳 · 날짜 · 쪽 번호 */
    private static final class Footer extends PdfPageEventHelper {
        private final Font font;
        private final String made = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy. M. d. HH:mm"));

        Footer(Font font) {
            this.font = font;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            Phrase left = new Phrase("TripSync 에서 만든 일정표 · " + made, font);
            Phrase right = new Phrase(String.valueOf(writer.getPageNumber()), font);
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_LEFT, left,
                    document.left(), document.bottom() - 24, 0);
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_RIGHT, right,
                    document.right(), document.bottom() - 24, 0);
        }
    }
}
