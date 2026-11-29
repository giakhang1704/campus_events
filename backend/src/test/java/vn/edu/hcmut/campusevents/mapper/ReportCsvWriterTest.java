package vn.edu.hcmut.campusevents.mapper;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import vn.edu.hcmut.campusevents.dto.report.EventReportResponse;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;

class ReportCsvWriterTest {
    private final ReportCsvWriter writer = new ReportCsvWriter();

    @Test
    void neutralizesFormulaPrefixesEvenAfterWhitespace() {
        for (String value :
                List.of("=SUM(1,2)", "+1", "-1", "@SUM(1)", "  =1", "\t=1", "\ufeff=1", "\ntext"))
            assertTrue(writer.cell(value).startsWith("\"'"));
        assertEquals("\"Tên \"\"Việt\"\", dòng\n2\"", writer.cell("Tên \"Việt\", dòng\n2"));
    }

    @Test
    void zeroRegistrationsStillExportSummaryAndNullRateWithoutNaN() {
        var now = OffsetDateTime.parse("2026-11-18T07:00:00Z");
        var s = new EventReportResponse(1, "Sự kiện", now, now, true, 0, 0, 0, 0, 0, 0L, null);
        String csv = new String(writer.write(s, List.of()), StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("\ufeff"));
        assertTrue(csv.contains("18/11/2026 14:00:00"));
        assertTrue(csv.contains("Sự kiện"));
        assertFalse(csv.contains("NaN"));
        assertFalse(csv.contains("Infinity"));
        assertTrue(csv.contains("TỔNG QUAN SỰ KIỆN"));
        assertTrue(csv.contains("DANH SÁCH SINH VIÊN"));
        assertTrue(csv.contains("Không áp dụng"));
        for (var field : List.of("generated_at", "has_ended", "registration_id", "event_id"))
            assertFalse(csv.contains(field));
        assertTrue(csv.indexOf("TỔNG QUAN") < csv.indexOf("MSSV"));
    }
    @Test
    void overviewAppearsOnceAndCancelledRowsHideHistoricalAttendance() {
        var now = OffsetDateTime.parse("2026-11-18T07:00:00Z");
        var summary = new EventReportResponse(1, "Hội thảo", now, now, true, 1, 0, 1, 1, 0, 0L, new java.math.BigDecimal("100.0"));
        var present = new vn.edu.hcmut.campusevents.dto.report.AttendanceRow(
                1, 1, 1, "2311486", "=SUM(1,2)", "a@example.test", "CSE", 4,
                "REGISTERED", "PRESENT", "PRESENT", "QR", now, 1);
        var cancelled = new vn.edu.hcmut.campusevents.dto.report.AttendanceRow(
                2, 1, 2, "2311487", "Sinh viên B", "b@example.test", "CSE", 2,
                "CANCELLED", "PRESENT", "NOT_APPLICABLE", "QR", now, 1);
        String csv = new String(writer.write(summary, List.of(present, cancelled)), StandardCharsets.UTF_8);
        assertEquals(1, csv.split("TỔNG QUAN SỰ KIỆN", -1).length - 1);
        assertTrue(csv.contains("'=SUM(1,2)"));
        assertTrue(csv.contains("Có mặt"));
        assertTrue(csv.contains("18/11/2026 14:00:00"));
        assertTrue(csv.contains("\"Đã hủy\",\"Không áp dụng\",\"\",\"\""));
    }

}
