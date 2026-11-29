UPDATE campus.users SET version=version+1,updated_at=clock_timestamp()
WHERE id IN (SELECT user_id FROM campus.student_profiles WHERE study_year>4);
UPDATE campus.student_profiles SET study_year=4 WHERE study_year>4;

UPDATE campus.events SET version=version+1,updated_at=clock_timestamp()
WHERE id IN (SELECT event_id FROM campus.event_study_years WHERE study_year>4);
INSERT INTO campus.event_study_years(event_id,study_year)
SELECT DISTINCT event_id,4 FROM campus.event_study_years WHERE study_year>4
ON CONFLICT(event_id,study_year) DO NOTHING;
DELETE FROM campus.event_study_years WHERE study_year>4;

ALTER TABLE campus.student_profiles ADD CONSTRAINT student_year_one_to_four CHECK(study_year BETWEEN 1 AND 4);
ALTER TABLE campus.event_study_years ADD CONSTRAINT event_year_one_to_four CHECK(study_year BETWEEN 1 AND 4);
