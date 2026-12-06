-- Keep cancelled events and their registration/attendance history.
ALTER TABLE campus.events DROP CONSTRAINT events_status_check;
ALTER TABLE campus.events ADD CONSTRAINT events_status_check CHECK(status IN ('DRAFT','PUBLISHED','CANCELLED'));
DO $$ DECLARE c record; BEGIN
    FOR c IN SELECT conname FROM pg_constraint WHERE conrelid='campus.events'::regclass
        AND contype='c' AND pg_get_constraintdef(oid) LIKE '%published_at%'
    LOOP EXECUTE format('ALTER TABLE campus.events DROP CONSTRAINT %I', c.conname); END LOOP;
END $$;
ALTER TABLE campus.events ADD CONSTRAINT event_publication_status CHECK (
    (status='DRAFT' AND published_at IS NULL) OR (status='PUBLISHED' AND published_at IS NOT NULL) OR status='CANCELLED'
);
ALTER TABLE campus.email_outbox DROP CONSTRAINT email_outbox_kind_check;
ALTER TABLE campus.email_outbox ADD CONSTRAINT email_outbox_kind_check
    CHECK(kind IN ('REGISTRATION_CONFIRMED','WAITLIST_PROMOTED','EVENT_CHANGED','EVENT_CANCELLED'));
