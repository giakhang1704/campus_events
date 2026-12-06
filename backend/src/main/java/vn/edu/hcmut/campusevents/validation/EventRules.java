package vn.edu.hcmut.campusevents.validation;

import org.springframework.stereotype.Component;

import vn.edu.hcmut.campusevents.exception.ApiException;
import vn.edu.hcmut.campusevents.model.Event;
import vn.edu.hcmut.campusevents.model.EventContent;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.OffsetDateTime;

/** Pure business rules, independent of HTTP and database access. */
@Component
public class EventRules {
    public static void requireChangeDeadline(Event event, OffsetDateTime now) {
        if (event.status() == vn.edu.hcmut.campusevents.model.EventStatus.CANCELLED)
            throw new ApiException(409, "EVENT_CANCELLED", "Sự kiện đã bị hủy.");
        requireSixHours(event.startsAt(), now);
    }

    public static void requireSixHours(OffsetDateTime startsAt, OffsetDateTime now) {
        if (now.isAfter(startsAt.minusHours(6)))
            throw new ApiException(409, "EVENT_CHANGE_CLOSED", "Chỉ được sửa hoặc hủy chậm nhất 6 giờ trước khi sự kiện bắt đầu.");
    }

    /** Drafts open now when their chosen opening has passed; published history stays unchanged. */
    public EventContent prepareTimes(Event before, EventContent content, OffsetDateTime now) {
        boolean draft = before == null || before.status() == vn.edu.hcmut.campusevents.model.EventStatus.DRAFT;
        var opens = draft && content.registrationOpensAt().isBefore(now) ? now : content.registrationOpensAt();
        var next = new EventContent(content.title(), content.description(), content.location(), content.organizationUnitId(),
                opens, content.registrationClosesAt(), content.startsAt(), content.endsAt(), content.capacity(),
                content.departmentIds(), content.studyYears(), content.version());
        Map<String, OffsetDateTime> values = Map.of("registrationOpensAt", opens,
                "registrationClosesAt", next.registrationClosesAt(), "startsAt", next.startsAt(), "endsAt", next.endsAt());
        Map<String, OffsetDateTime> old = before == null ? Map.of() : Map.of("registrationOpensAt", before.registrationOpensAt(),
                "registrationClosesAt", before.registrationClosesAt(), "startsAt", before.startsAt(), "endsAt", before.endsAt());
        Map<String, String> errors = new LinkedHashMap<>();
        values.forEach((field, value) -> {
            boolean changed = before == null || !value.isEqual(old.get(field));
            if ((draft || changed) && value.isBefore(now)) errors.put(field, "Thời gian không được ở quá khứ.");
        });
        if (!errors.isEmpty()) throw new ApiException(400, "PAST_EVENT_TIME", "Vui lòng kiểm tra thời gian sự kiện.", errors);
        validateContent(next);
        return next;
    }

    public void validateContent(EventContent content) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (content.studyYears().stream().anyMatch(year -> year < 1 || year > 4))
            fields.put("studyYears", "Năm học phải từ 1 đến 4.");
        if (!content.registrationOpensAt().isBefore(content.registrationClosesAt())) {
            fields.put("registrationClosesAt", "Đóng đăng ký phải sau mở đăng ký.");
        }
        if (content.registrationClosesAt().isAfter(content.startsAt())) {
            fields.put("startsAt", "Bắt đầu phải bằng hoặc sau đóng đăng ký.");
        }
        if (!content.startsAt().isBefore(content.endsAt())) {
            fields.put("endsAt", "Kết thúc phải sau bắt đầu sự kiện.");
        }
        if (new HashSet<>(content.departmentIds()).size() != content.departmentIds().size()) {
            fields.put("departmentIds", "Không chọn khoa trùng nhau.");
        }
        if (new HashSet<>(content.studyYears()).size() != content.studyYears().size()) {
            fields.put("studyYears", "Không chọn năm học trùng nhau.");
        }
        if (!fields.isEmpty()) {
            throw new ApiException(
                    400, "INVALID_EVENT", "Vui lòng kiểm tra thông tin sự kiện.", fields);
        }
    }

    public void requireVersion(Event event, Integer version) {
        if (version == null) {
            throw new ApiException(
                    400,
                    "VERSION_REQUIRED",
                    "Cần phiên bản sự kiện để lưu thay đổi.",
                    Map.of("version", "Vui lòng tải lại sự kiện trước khi lưu."));
        }
        if (event.version() != version) {
            throw new ApiException(
                    409,
                    "VERSION_CONFLICT",
                    "Sự kiện đã được cập nhật. Hãy tải lại và đối chiếu nội dung trước khi lưu.");
        }
    }

    public void validateParticipantImpact(
            Event before, EventContent next, int registered, int waiting) {
        if (next.capacity() < registered) {
            throw new ApiException(
                    409,
                    "CAPACITY_BELOW_REGISTERED",
                    "Sức chứa không được thấp hơn số đã đăng ký.");
        }
        if (registered == 0) return;
        boolean eligibilityChanged =
                !new HashSet<>(before.departmentIds()).equals(new HashSet<>(next.departmentIds()))
                        || !new HashSet<>(before.studyYears())
                                .equals(new HashSet<>(next.studyYears()));
        if (eligibilityChanged) {
            throw new ApiException(
                    409,
                    "REGISTERED_ELIGIBILITY_CHANGE",
                    "Chưa thể đổi giới hạn đối tượng khi đã có người đăng ký; cần đối chiếu đăng ký"
                            + " hiện có.");
        }
    }

    public boolean importantChange(Event before, EventContent next) {
        return !before.location().equals(next.location().trim())
                || !before.registrationOpensAt().isEqual(next.registrationOpensAt())
                || !before.registrationClosesAt().isEqual(next.registrationClosesAt())
                || !before.startsAt().isEqual(next.startsAt())
                || !before.endsAt().isEqual(next.endsAt());
    }
}
