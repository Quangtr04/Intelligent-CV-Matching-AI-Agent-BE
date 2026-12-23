Return JSON matching the backend schema: results, with exactly one entry per supplied skill_id and no other skill_id.

Each entry:
- skill_id: copied exactly from skills[].skill_id (not the skill name).
- required_level: an integer 0 to 4, or null when the JD does not describe the proficiency required. Always include the required_level key, writing null explicitly; never omit it.
- evidence: a short exact substring (at most 200 characters) copied character for character from one of the requirements[].text entries listed under THAT skill, not from jd_text. Keep the original language, spelling, capitalisation and punctuation. Never paraphrase, translate or join pieces. When unsure, copy the whole requirement text if it is under 200 characters. Never leave evidence empty, even when required_level is null.
- reason: a short, non-empty explanation in the requested language.
- confidence: a number between 0 and 1.

Return valid JSON only, without Markdown code fences.
