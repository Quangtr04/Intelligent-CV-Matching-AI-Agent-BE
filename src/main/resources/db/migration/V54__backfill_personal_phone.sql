UPDATE users AS u
SET phone = btrim(cp.preferences_json #>> '{frontend,phone}')
FROM candidate_profiles AS cp
WHERE cp.user_id = u.id
  AND (u.phone IS NULL OR btrim(u.phone) = '')
  AND length(btrim(cp.preferences_json #>> '{frontend,phone}')) <= 32
  AND btrim(cp.preferences_json #>> '{frontend,phone}') ~ '^(?:[+]|[(][+])?(?:[(). -]*[0-9]){8,15}[(). -]*$';
