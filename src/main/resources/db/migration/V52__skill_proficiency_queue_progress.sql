ALTER TABLE market_job_posts
    ADD COLUMN skill_proficiency_progress jsonb;

ALTER TABLE market_job_posts
    DROP CONSTRAINT IF EXISTS market_job_posts_skill_proficiency_status_check;

ALTER TABLE market_job_posts
    ADD CONSTRAINT market_job_posts_skill_proficiency_status_check
        CHECK (skill_proficiency_status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'RETRY', 'FAILED'));
