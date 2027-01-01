ALTER TABLE consultation_advice_reports
    ADD COLUMN career_draft jsonb CHECK (jsonb_typeof(career_draft) = 'object'),
    ADD COLUMN career_publication jsonb CHECK (jsonb_typeof(career_publication) = 'object'),
    ADD COLUMN career_status varchar(20) CHECK (career_status IN ('DRAFT', 'PUBLISHED', 'UNPUBLISHED')),
    ADD COLUMN career_version bigint NOT NULL DEFAULT 0 CHECK (career_version >= 0),
    ADD COLUMN career_published_version bigint,
    ADD COLUMN career_created_at timestamptz,
    ADD COLUMN career_updated_at timestamptz,
    ADD COLUMN career_published_at timestamptz,
    ADD COLUMN career_updated_by uuid REFERENCES users(id),
    ADD COLUMN career_published_by uuid REFERENCES users(id),
    ADD CHECK (career_status IS DISTINCT FROM 'PUBLISHED' OR
        (career_publication IS NOT NULL AND career_published_at IS NOT NULL));
