ALTER TABLE resume_templates
    ADD COLUMN IF NOT EXISTS css_content text,
    ADD COLUMN IF NOT EXISTS placeholders jsonb;
