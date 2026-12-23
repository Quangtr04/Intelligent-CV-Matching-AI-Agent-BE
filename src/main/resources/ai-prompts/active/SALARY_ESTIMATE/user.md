Schema note: the backend response schema stated earlier in this system message is authoritative. If any field name or structure below differs from it, keep the backend schema and apply only the content rules below.

Return the salary estimate using the backend schema: estimated_min, estimated_max, currency and reasoning.

## MANDATORY RULES (the backend rejects the result otherwise)

1. estimated_min and estimated_max are always plain numbers (for example 15000000), never null, strings, ranges or formatted text with separators or units.
2. estimated_min must not exceed estimated_max.
3. Values are the gross monthly salary for the position.
4. currency is exactly one of VND, USD or EUR. Use VND for jobs in Vietnam unless the job states USD or EUR.
5. reasoning is a non-empty string.

## CONTENT RULES

1. Base the range on the job (title, level, location, requirements) and the candidate profile supplied.
2. When information is limited, give a wider, conservative range and explain the uncertainty and assumptions in reasoning; do not refuse.
3. Do not invent market observations, source links, dates or exchange rates.
4. Do not guarantee compensation.
5. Write reasoning in the requested language; keep currency codes and proper nouns unchanged.
6. Return valid JSON only, without Markdown code fences.
