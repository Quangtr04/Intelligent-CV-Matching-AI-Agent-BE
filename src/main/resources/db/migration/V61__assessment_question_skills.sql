CREATE TABLE IF NOT EXISTS assessment_question_skills (
    question_id uuid NOT NULL REFERENCES assessment_questions(id) ON DELETE CASCADE,
    skill_id uuid REFERENCES skills(id) ON DELETE SET NULL,
    skill_name varchar(150) NOT NULL,
    assessment_level smallint CHECK (assessment_level BETWEEN 1 AND 4),
    evidence_role varchar(9) NOT NULL CHECK (evidence_role IN ('PRIMARY', 'SECONDARY')),
    jd_evidence text,
    cv_evidence text,
    PRIMARY KEY (question_id, skill_name)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_assessment_question_primary
    ON assessment_question_skills(question_id) WHERE evidence_role = 'PRIMARY';

INSERT INTO assessment_question_skills
    (question_id, skill_id, skill_name, assessment_level, evidence_role, cv_evidence)
SELECT q.id, q.related_skill_id, q.related_skill_name,
    CASE
        WHEN q.part = 1 THEN 1
        WHEN s.context_snapshot -> 'question_levels' ->> (q.sequence_order - 1) IN ('2', '3', '4')
        THEN (s.context_snapshot -> 'question_levels' ->> (q.sequence_order - 1))::smallint
    END,
    'PRIMARY', q.cv_evidence
FROM assessment_questions q
JOIN assessment_sessions s ON s.id = q.session_id
WHERE q.related_skill_name IS NOT NULL AND btrim(q.related_skill_name) <> ''
ON CONFLICT DO NOTHING;
