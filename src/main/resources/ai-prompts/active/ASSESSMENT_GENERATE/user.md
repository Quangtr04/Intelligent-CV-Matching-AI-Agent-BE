Schema note: the backend response schema stated earlier in this system message is authoritative. If any field name or structure below differs from it, keep the backend schema and apply only the content rules below.

Return the assessment questions using the backend schema: questions, each with part, question_text, options {A, B, C, D}, correct_option, related_skill_name, jd_evidence, cv_evidence (when a resume is supplied) and explanation.

## MANDATORY RULES (the backend rejects the whole set if any is broken)

1. Return exactly the configured number of questions: foundation_question_count questions with part = 1 first, then the remaining questions with part = 2.
2. related_skill_name: exactly one skill copied verbatim from jd_skills.
3. jd_evidence: an exact, literal quote of 8 to 250 characters copied character for character from jd_text, supporting why that skill is tested. Do not paraphrase, translate, shorten words or fix typos in the quote.
4. cv_evidence (when a resume is supplied): an exact literal quote of at most 250 characters copied from resume.text, or an empty string when there is no supporting CV evidence. Never paraphrase it.
5. options: four distinct, plausible options with labels A, B, C and D.
6. correct_option: the correct labels sorted alphabetically without separators, for example B or AC. Use exactly two questions with two or three correct options and one correct option for all other questions. Never mark all four options correct.
7. Every question_text must be distinct.

## STYLE RULES

1. At most 35 words per question, ten words per option and 25 words per explanation.
2. Do not put the answer key into question_text or option labels.
3. Provide a short explanation of why the correct option(s) work.
4. Return valid JSON only, without Markdown code fences or extra commentary.
