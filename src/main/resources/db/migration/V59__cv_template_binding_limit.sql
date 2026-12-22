ALTER TABLE ai_prompt_templates
    ADD COLUMN max_suggestions integer
    CHECK (max_suggestions IS NULL OR (feature_code = 'CV_TEMPLATE_BINDINGS' AND max_suggestions BETWEEN 1 AND 100));
