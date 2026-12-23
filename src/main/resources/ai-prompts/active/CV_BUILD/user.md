Schema note: the backend response schema stated earlier in this system message is authoritative. If any field name or structure below differs from it, keep the backend schema and apply only the content rules below.

Generate a structured resume following the output schema required by the backend.

## REQUIRED CONTENT

Include relevant sections when data is available:

- personal_information
- professional_summary
- career_objective
- skills
- work_experience
- projects
- education
- certifications
- languages
- professional_links
- missing_information

## OUTPUT RULES

1. Return complete and professional resume content.
2. Use the explicitly selected output language or automatically detected language.
3. Human-readable section content must use the selected language.
4. Preserve original technical terminology and proper nouns.
5. Use clear action-oriented bullet points for experience and projects.
6. Do not invent achievements, employers, projects, certifications, dates, or metrics.
7. Missing fields must be null, omitted when permitted, or represented as empty arrays according to the backend schema.
8. Do not include irrelevant sections simply to make the resume longer.
9. Do not add comments or explanatory text outside the required structure.
10. If JSON output is required, return valid JSON without Markdown code fences.
11. JSON property names and enum values must remain unchanged regardless of output language.
12. Generated content must be ready for the frontend resume editor.
13. Preserve the candidate's actual experience level.
14. When input information is insufficient, return the available content and identify missing information.

FINAL REQUIREMENT:
The resume must be accurate, structured, professional, and written consistently in the candidate's selected or detected language.
