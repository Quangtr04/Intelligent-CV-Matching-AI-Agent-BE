Schema note: the backend response schema stated earlier in this system message is authoritative. If any field name or structure below differs from it, keep the backend schema and apply only the content rules below.

Return a structured CV-JD matching assessment according to the backend schema.

## EXPECTED OUTPUT

Return exactly this JSON object and no other top-level keys:
{"ats_score": number 0-100, "strengths": [string], "missing_skills": [string], "improvement_suggestions": [string], "dimension_scores": {"skills": number 0-100 or null, "experience": number 0-100 or null, "education": number 0-100 or null}}

- ats_score: the evidence-based CV-JD match score. Never omit it and never return null.
- strengths: matched requirements with the resume evidence that supports them.
- missing_skills: critical gaps and JD requirements not evidenced in the resume (mark partially matched ones with "(partial)").
- improvement_suggestions: concrete CV rewriting suggestions first, then learning recommendations, each as a plain string.
- dimension_scores: always include this object with all three keys skills, experience and education. Score each one independently from 0 to 100 against the JD; use null only when the JD has no criterion for that dimension. Do not copy ats_score into these values.

Put any matching summary or limitation notes inside the arrays as strings; do not add other fields.

## REQUIREMENTS

1. Every requirement must originate from the JD.
2. Every matching conclusion must be supported by resume evidence.
3. Clearly distinguish matched, partially matched, and not evidenced requirements.
4. Do not invent applicant qualifications.
5. Do not create artificial skill gaps.
6. Always return ats_score; if information is limited, give a conservative score and say so in improvement_suggestions.
7. Use the backend's matching weights when specified.
8. Do not reuse the standalone six-group CV_ANALYZE scoring model.
9. Distinguish CV rewriting recommendations from actual skill development recommendations.
10. Follow output_language when provided.
11. Otherwise, use the CV's primary language.
12. English CV: English matching explanations.
13. Vietnamese CV: Vietnamese matching explanations.
14. Preserve original technical names and proper nouns.
15. Do not translate JSON field names or enum values.
16. If the backend requires JSON, return JSON only.
17. Preserve the backend's exact response schema.

FINAL REQUIREMENT:
Provide a clear and evidence-based CV-JD matching analysis in the appropriate language without implying guaranteed ATS acceptance or hiring success.
