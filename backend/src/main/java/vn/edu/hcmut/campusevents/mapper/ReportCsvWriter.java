package vn.edu.hcmut.campusevents.mapper;

import org.springframework.stereotype.Component;

import vn.edu.hcmut.campusevents.dto.report.*;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Component
public class ReportCsvWriter {
    public String cell(Object value) {
        String text = value == null ? "" : value.toString();
        int i = 0;
        while (i < text.length()
                && (Character.isWhitespace(text.charAt(i))
                        || Character.isSpaceChar(text.charAt(i))
                        || text.charAt(i) == '\ufeff')) i++;
        if ((!text.isEmpty() && "\t\r\n".indexOf(text.charAt(0)) >= 0)
                || (i < text.length() && "=+-@".indexOf(text.charAt(i)) >= 0)) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private String time(OffsetDateTime value) {
        return value == null
                ? ""
                : value.withOffsetSameInstant(ZoneOffset.ofHours(7))
                        .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
    }

    private void row(StringBuilder output, Object... values) {
        for (int i = 0; i < values.length; i++) {
            if (i > 0) output.append(',');
            output.append(cell(values[i]));
        }
        output.append("\r\n");
    }

    public byte[] write(EventReportResponse summary, List<AttendanceRow> rows) {
        var out = new StringBuilder("\ufeff");
        row(out, "TỔNG QUAN SỰ KIỆN");
        row(out, "Sự kiện", summary.title());
        row(out, "Kết thúc", time(summary.endsAt()));
        row(out, "Múi giờ", "Giờ Việt Nam (UTC+07:00)");
        row(out, "Đăng ký chính thức", summary.registeredCount());
        row(out, "Danh sách chờ", summary.waitingCount());
        row(out, "Đã hủy", summary.cancelledCount());
        row(out, "Có mặt", summary.presentCount());
        row(out, "Chưa ghi nhận", summary.notRecordedCount());
        row(out, "Vắng", summary.absentCount() == null ? "Chưa xác định" : summary.absentCount());
        row(out, "Tỷ lệ có mặt (%)", summary.attendanceRate() == null ? "Không áp dụng" : summary.attendanceRate());
        row(out);
        row(out, "DANH SÁCH SINH VIÊN");
        row(out, "MSSV", "Họ và tên", "Email", "Khoa", "Năm học",
                "Trạng thái đăng ký", "Kết quả điểm danh", "Thời gian điểm danh", "Phương thức");
        for (var r : rows) {
            boolean applicable = !"NOT_APPLICABLE".equals(r.attendanceState());
            row(out, r.studentCode(), r.fullName(), r.email(), r.department(), r.studyYear(),
                    label(r.registrationStatus()), label(r.attendanceState()),
                    applicable ? time(r.recordedAt()) : "", applicable ? label(r.method()) : "");
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String label(String value) {
        if (value == null) return "";
        return switch (value) {
            case "REGISTERED" -> "Đã đăng ký";
            case "WAITLISTED" -> "Danh sách chờ";
            case "CANCELLED" -> "Đã hủy";
            case "PRESENT" -> "Có mặt";
            case "NOT_RECORDED" -> "Chưa ghi nhận";
            case "ABSENT" -> "Vắng";
            case "NOT_APPLICABLE" -> "Không áp dụng";
            case "MANUAL" -> "Thủ công";
            case "SYSTEM" -> "";
            default -> value;
        };
    }
}
