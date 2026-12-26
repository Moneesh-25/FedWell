-- FedWell Incremental Schema Update: Questionnaire Score Precision (numeric(5,4))
-- Version-controlled record of the manual production migration applied and verified
-- against public.daily_records and public.ml_dataset.
--
-- IMPORTANT:
-- - Do NOT apply this script to the live production database if it has already been
--   applied manually. Automatic production deployment remains disabled.
-- - Historical baseline `20261214000000_fedwell_baseline.sql` is preserved unchanged
--   and does not create `public.ml_dataset`.
-- - Isolated restoration order into a clean environment:
--     1. supabase/schema/20261214000000_fedwell_baseline.sql
--     2. supabase/schema/20261225000000_questionnaire_decimal_scores.sql
-- - `DROP VIEW IF EXISTS ... RESTRICT` safely drops the dependent `ml_dataset` view
--   when upgrading an existing database without cascading unexpected dependencies,
--   while remaining safe right after the baseline snapshot where the view is absent.

BEGIN;

DROP VIEW IF EXISTS public.ml_dataset RESTRICT;

-- Existing CHECK constraints (`CHECK (score BETWEEN 1 AND 5)`) remain preserved in place.
ALTER TABLE public.daily_records
    ALTER COLUMN habitual_checking_score TYPE numeric(5,4),
    ALTER COLUMN perceived_overuse_score TYPE numeric(5,4),
    ALTER COLUMN state_fomo_score TYPE numeric(5,4);

CREATE VIEW public.ml_dataset
WITH (security_invoker = true) AS
SELECT
    p.participant_code,
    d.local_date,
    d.total_screen_minutes,
    d.unlock_count,
    d.app_open_count,
    d.app_switch_count,
    d.unique_apps_used,
    d.session_count,
    d.average_session_seconds,
    d.longest_session_seconds,
    d.short_session_count,
    d.average_session_gap_seconds,
    d.night_usage_minutes,
    d.habitual_checking_score,
    d.perceived_overuse_score,
    d.state_fomo_score
FROM public.daily_records AS d
JOIN public.participants AS p
    ON p.id = d.participant_id;

ALTER VIEW public.ml_dataset OWNER TO postgres;

REVOKE ALL ON TABLE public.ml_dataset
FROM PUBLIC, anon, authenticated, service_role;

-- Reproduces the exact observed live production ACL:
-- {postgres=arwdDxtm/postgres,service_role=arwdDxtm/postgres}
-- Future task: harden service_role on public.ml_dataset to least-privilege SELECT only.
GRANT ALL ON TABLE public.ml_dataset
TO postgres;

GRANT ALL ON TABLE public.ml_dataset
TO service_role;

COMMIT;
