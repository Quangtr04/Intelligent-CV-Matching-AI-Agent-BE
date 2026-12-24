Schema note: the backend response schema stated earlier in this system message is authoritative. If any field name or structure below differs from it, keep the backend schema and apply only the content rules below.

Return the resume improvement result following the backend schema.

## EXPECTED FIELDS

- target_section
- original_text
- improved_text
- changes_explanation
- missing_information
- additional_suggestions

## REQUIREMENTS

1. improved_text must contain the rewritten content.
2. The rewritten content must be ready for candidate review.
3. Preserve original facts and meaning.
4. Do not invent achievements or technologies.
5. Only modify the selected section unless explicitly requested otherwise.
6. Provide brief explanations of important changes.
7. Use the original CV section language unless the user requests translation or specifies another output language.
8. For an English CV section, improved_text must normally be English.
9. For a Vietnamese CV section, improved_text must normally be Vietnamese.
10. Explanations should use the candidate's latest message language unless output_language is explicitly selected.
11. Keep technical terminology and proper nouns unchanged.
12. If information is missing, identify it instead of generating unsupported content.
13. Do not automatically confirm, save, or apply the proposed content.
14. If the API requires JSON, return JSON only.
15. Preserve the backend's exact property names and enum values.

FINAL REQUIREMENT:
Return an accurate, targeted, language-consistent resume improvement that the candidate can review before applying.
