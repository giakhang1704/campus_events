package vn.edu.hcmut.campusevents.validation;

import org.junit.jupiter.api.Test;
import jakarta.validation.Validation;
import vn.edu.hcmut.campusevents.dto.auth.RegisterRequest;
import static org.junit.jupiter.api.Assertions.*;

class StudyYearTest {
    @Test void registrationOnlyAcceptsYearsOneToFour() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            for (int year : new int[]{0,1,4,5,32767}) {
                var request = new RegisterRequest("Student", "student@example.test", "12345678", "TEST001", 1L, year);
                assertEquals(year >= 1 && year <= 4, factory.getValidator().validate(request).isEmpty());
            }
        }
    }
}
