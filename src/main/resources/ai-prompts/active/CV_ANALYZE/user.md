Schema note: the backend response schema stated earlier in this system message is authoritative. If any field name or structure below differs from it, keep the backend schema and apply only the content rules below.

Return ONE JSON object with exactly these top-level fields (the backend reads only these; anything else is discarded and the CV would show a score of 0):

- content_score: number 0 to 100 (provisional content score).
- ats_score: number 0 to 100, computed with the six-group EduNexus ATS rubric in the system message (earned points over the assessable weight, plus at most 2 certificate points, capped at 100). Never null.
- summary: at most two short sentences.
- strengths: array of short strings.
- issues: array of short strings.
- suggestions: at most three objects {category, severity, original_content, suggested_content, explanation}; category is a criterion code, severity is LOW, MEDIUM or HIGH. Use [] when no change is justified.
- content_quality: {rubric_version: "cv-content-v1", criteria: [six objects in this order: SKILL_RELEVANCE, EXPERIENCE_DEPTH, PROJECT_COMPLEXITY, ACHIEVEMENT_IMPACT, EDUCATION_RELEVANCE, CONTENT_COMPLETENESS]}.
- writing_quality: {rubric_version: "cv-writing-v1", criteria: [five objects in this order: BULLET_STRUCTURE, PUNCTUATION_CONSISTENCY, PROFESSIONAL_WORDING, CONCISENESS, ACHIEVEMENT_CLARITY], limitations: array of short strings}.

Each criterion object: {code, status, score, feedback, evidence}. status is ASSESSED, NOT_APPLICABLE or INSUFFICIENT_EVIDENCE. score is 0 to 100 when ASSESSED, otherwise null. evidence is an array of at most one or two exact short quotes from the CV ([] when none).

Use the six ATS groups only to compute ats_score; do not return groups, ATS criteria, base_score, final_score, provisional_score, earned_score or bonus fields. Do not compute content, writing or overall totals; the server does. Return valid JSON only, without Markdown code fences.
