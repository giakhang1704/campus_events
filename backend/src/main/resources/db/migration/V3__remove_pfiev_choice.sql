-- Remove unused PFIEV data. Referenced legacy IDs are retained for historical integrity;
-- DepartmentCatalog excludes PFIEV from every selectable catalog and validates new writes.
DELETE FROM campus.departments d
WHERE d.code = 'PFIEV'
  AND NOT EXISTS (SELECT 1 FROM campus.student_profiles s WHERE s.department_id=d.id)
  AND NOT EXISTS (SELECT 1 FROM campus.event_departments e WHERE e.department_id=d.id);
