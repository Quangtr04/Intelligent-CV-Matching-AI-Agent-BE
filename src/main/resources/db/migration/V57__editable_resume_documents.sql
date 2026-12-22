CREATE TABLE resume_template_word_documents (
    template_id uuid PRIMARY KEY REFERENCES resume_templates(id) ON DELETE CASCADE,
    content bytea NOT NULL,
    CHECK (octet_length(content) BETWEEN 1 AND 10485760)
);

CREATE TABLE resume_word_documents (
    resume_id uuid PRIMARY KEY REFERENCES resumes(id) ON DELETE CASCADE,
    template_id uuid REFERENCES resume_templates(id) ON DELETE SET NULL,
    content bytea NOT NULL,
    CHECK (octet_length(content) BETWEEN 1 AND 10485760)
);
