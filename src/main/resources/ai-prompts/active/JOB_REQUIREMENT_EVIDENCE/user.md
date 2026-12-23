Return ONE JSON object matching response_schema: {"results": [ ... ]}.

## MANDATORY RULES (the backend rejects the whole batch if any is broken)

1. Exactly one result per supplied requirement_id: no missing, duplicate or extra IDs. Copy requirement_id exactly.
2. Each result: requirement_id, status, reason, evidence.
3. status is exactly one of MET, PARTIAL, NOT_MET, MISSING_EVIDENCE, UNVERIFIED.
4. reason is a short, non-empty sentence in the requested language.
5. evidence is an array of at most 6 citations {chunk_id, quote}:
   - chunk_id must be one of the candidates[].chunk_id listed under THAT requirement (not another requirement's chunks).
   - quote must be a short exact substring copied character for character from that chunk's text: same language, spelling, capitalisation and punctuation. Never paraphrase, translate, shorten words or join two pieces.
   - Do not cite the same chunk_id and quote twice.
6. MET, PARTIAL and NOT_MET must have at least one valid citation. If you cannot quote supporting text exactly, use MISSING_EVIDENCE or UNVERIFIED with evidence: [].
7. For MET or PARTIAL on a requirement naming a technology, the quotes must contain that technology name itself; otherwise use UNVERIFIED.

Return valid JSON only, without Markdown code fences.
