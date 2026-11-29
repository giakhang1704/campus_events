package vn.edu.hcmut.campusevents.config;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DepartmentCatalogTest {
    @Test void onlyFacultyChoicesRemain() {
        assertEquals(11, DepartmentCatalog.ENTRIES.size());
        assertFalse(DepartmentCatalog.codes().contains("PFIEV"));
        assertTrue(DepartmentCatalog.codes().contains("CSE"));
    }
}
