package vn.edu.hcmut.campusevents.validation;

import org.junit.jupiter.api.Test;
import vn.edu.hcmut.campusevents.exception.ApiException;
import vn.edu.hcmut.campusevents.model.*;
import vn.edu.hcmut.campusevents.support.EventFixtures;
import java.time.OffsetDateTime;
import static org.junit.jupiter.api.Assertions.*;

class EventTimesTest {
    private final EventRules rules = new EventRules();
    @Test void draftOpeningMovesForwardWithoutChangingOtherDates() {
        var before = EventFixtures.event(7, EventStatus.DRAFT);
        var now = OffsetDateTime.parse("2026-11-10T12:00:00+07:00");
        var next = rules.prepareTimes(before, EventContent.from(before), now);
        assertEquals(now, next.registrationOpensAt());
        assertEquals(before.registrationClosesAt(), next.registrationClosesAt());
        assertEquals(before.startsAt(), next.startsAt());
    }
    @Test void expiredDraftCannotBePublishedByOnlyMovingItsOpening() {
        var before = EventFixtures.event(7, EventStatus.DRAFT);
        var error = assertThrows(ApiException.class, () -> rules.prepareTimes(before, EventContent.from(before),
                OffsetDateTime.parse("2026-11-12T12:00:00+07:00")));
        assertEquals("PAST_EVENT_TIME", error.code);
        assertTrue(error.fields.containsKey("endsAt"));
    }
    @Test void publishedHistoricalDatesMayRemainButCannotBeMovedToAnotherPastDate() {
        var before = EventFixtures.event(7, EventStatus.PUBLISHED);
        var c = EventContent.from(before);
        var now = OffsetDateTime.parse("2026-11-12T12:00:00+07:00");
        assertDoesNotThrow(() -> rules.prepareTimes(before, c, now));
        var changed = new EventContent(c.title(),c.description(),c.location(),c.organizationUnitId(),c.registrationOpensAt(),
                c.registrationClosesAt(),c.startsAt(),c.endsAt().plusMinutes(5),c.capacity(),c.departmentIds(),c.studyYears(),c.version());
        assertThrows(ApiException.class, () -> rules.prepareTimes(before, changed, now));
    }
    @org.junit.jupiter.api.Test
    void changeDeadlineIsInclusiveAndCannotBeBypassedWithNewStartTime() {
        var start = java.time.OffsetDateTime.parse("2030-01-01T12:00:00+07:00");
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> EventRules.requireSixHours(start,start.minusHours(6)));
        org.junit.jupiter.api.Assertions.assertThrows(vn.edu.hcmut.campusevents.exception.ApiException.class,
                () -> EventRules.requireSixHours(start,start.minusHours(6).plusNanos(1)));
    }

}
