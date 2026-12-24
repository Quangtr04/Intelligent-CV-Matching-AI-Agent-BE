Schema note: the backend response schema stated earlier in this system message is authoritative. If any field name or structure below differs from it, keep the backend schema and apply only the content rules below.

Return all three fields of the backend schema, each a non-empty string:

- subject: a concise email subject line naming the position.
- email: the application email body, at most 120 words.
- cover_letter: the cover letter, at most 200 words.

## OUTPUT RULES

1. Always write a new email and cover letter for the supplied job. Never return a review, score or empty field.
2. Use only supplied candidate facts. Never invent facts, names or contact details.
3. Both texts must be ready for the candidate to review and edit.
4. Use the requested response language.
5. Return valid JSON only, without Markdown code fences.
