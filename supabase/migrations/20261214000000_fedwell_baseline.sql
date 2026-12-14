-- FedWell Backend Baseline Schema Migration
-- Manually reconstructed schema-only application baseline based on verified
-- production metadata retrieved on 2026-12-14.
--
-- IMPORTANT:
-- - This file is NOT a complete pg_dump or historical migration sequence.
-- - Do NOT apply this baseline to the existing production Supabase database.
-- - Assumes a clean Supabase PostgreSQL environment with standard Supabase
--   roles available (`postgres`, `anon`, `authenticated`, `service_role`).

-- ============================================================================
-- 1. Extensions
-- ============================================================================

CREATE SCHEMA IF NOT EXISTS extensions;

CREATE EXTENSION IF NOT EXISTS pgcrypto
WITH SCHEMA extensions;

-- ============================================================================
-- 2. Application Tables
-- ============================================================================

CREATE TABLE public.participants (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    participant_code text NOT NULL,
    device_token_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    active boolean NOT NULL DEFAULT true,

    CONSTRAINT participants_pkey
        PRIMARY KEY (id),

    CONSTRAINT participants_participant_code_key
        UNIQUE (participant_code)
);

CREATE TABLE public.participant_invites (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    participant_code text NOT NULL,
    invite_code_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL
        DEFAULT (now() + INTERVAL '7 days'),
    used_at timestamptz,
    participant_id uuid,

    CONSTRAINT participant_invites_pkey
        PRIMARY KEY (id),

    CONSTRAINT participant_invites_participant_code_key
        UNIQUE (participant_code),

    CONSTRAINT participant_invites_invite_code_hash_key
        UNIQUE (invite_code_hash),

    CONSTRAINT participant_invites_participant_id_key
        UNIQUE (participant_id),

    CONSTRAINT participant_invites_participant_id_fkey
        FOREIGN KEY (participant_id)
        REFERENCES public.participants(id),

    CONSTRAINT participant_invites_invite_code_hash_check
        CHECK (length(invite_code_hash) = 64),

    CONSTRAINT participant_invites_check
        CHECK (expires_at > created_at),

    CONSTRAINT participant_invites_check1
        CHECK (
            (used_at IS NULL AND participant_id IS NULL)
            OR
            (used_at IS NOT NULL AND participant_id IS NOT NULL)
        )
);

CREATE TABLE public.daily_records (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    participant_id uuid NOT NULL,
    record_key text NOT NULL,
    local_date date NOT NULL,
    timezone text NOT NULL DEFAULT 'Asia/Kolkata',
    total_screen_minutes integer NOT NULL,
    app_usage jsonb NOT NULL DEFAULT '{}'::jsonb,
    habitual_checking_score integer,
    perceived_overuse_score integer,
    state_fomo_score integer,
    intervention_type text,
    intervention_followed boolean,
    created_at timestamptz NOT NULL DEFAULT now(),
    unlock_count integer,
    app_open_count integer,
    app_switch_count integer,
    unique_apps_used integer,
    session_count integer,
    average_session_seconds double precision,
    longest_session_seconds integer,
    short_session_count integer,
    average_session_gap_seconds double precision,
    night_usage_minutes integer,

    CONSTRAINT daily_records_pkey
        PRIMARY KEY (id),

    CONSTRAINT daily_records_participant_id_fkey
        FOREIGN KEY (participant_id)
        REFERENCES public.participants(id),

    CONSTRAINT daily_records_participant_id_local_date_key
        UNIQUE (participant_id, local_date),

    CONSTRAINT daily_records_total_screen_minutes_check
        CHECK (total_screen_minutes >= 0),

    CONSTRAINT daily_records_habitual_checking_score_check
        CHECK (habitual_checking_score BETWEEN 1 AND 5),

    CONSTRAINT daily_records_perceived_overuse_score_check
        CHECK (perceived_overuse_score BETWEEN 1 AND 5),

    CONSTRAINT daily_records_state_fomo_score_check
        CHECK (state_fomo_score BETWEEN 1 AND 5),

    CONSTRAINT daily_records_unlock_count_check
        CHECK (unlock_count >= 0),

    CONSTRAINT daily_records_app_open_count_check
        CHECK (app_open_count >= 0),

    CONSTRAINT daily_records_app_switch_count_check
        CHECK (app_switch_count >= 0),

    CONSTRAINT daily_records_unique_apps_used_check
        CHECK (unique_apps_used >= 0),

    CONSTRAINT daily_records_session_count_check
        CHECK (session_count >= 0),

    CONSTRAINT daily_records_average_session_seconds_check
        CHECK (average_session_seconds >= 0),

    CONSTRAINT daily_records_longest_session_seconds_check
        CHECK (longest_session_seconds >= 0),

    CONSTRAINT daily_records_short_session_count_check
        CHECK (short_session_count >= 0),

    CONSTRAINT daily_records_average_session_gap_seconds_check
        CHECK (average_session_gap_seconds >= 0),

    CONSTRAINT daily_records_night_usage_minutes_check
        CHECK (night_usage_minutes BETWEEN 0 AND 420)
);

-- ============================================================================
-- 3. Registration RPC
-- ============================================================================

CREATE OR REPLACE FUNCTION public.register_participant(
    p_invite_code_hash text,
    p_device_token_hash text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path TO ''
AS $function$
DECLARE
    v_invite public.participant_invites%ROWTYPE;
    v_participant_id UUID;
BEGIN
    -- Validate hash format
    IF p_invite_code_hash IS NULL
       OR p_invite_code_hash !~ '^[0-9a-f]{64}$'
       OR p_device_token_hash IS NULL
       OR p_device_token_hash !~ '^[0-9a-f]{64}$'
    THEN
        RAISE EXCEPTION 'Invalid registration credentials';
    END IF;

    -- Find and lock the invitation
    SELECT *
    INTO v_invite
    FROM public.participant_invites
    WHERE invite_code_hash = p_invite_code_hash
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Invalid invitation';
    END IF;

    -- Check whether invitation is already used
    IF v_invite.used_at IS NOT NULL THEN
        RAISE EXCEPTION 'Invitation already used';
    END IF;

    -- Check invitation expiry
    IF v_invite.expires_at <= clock_timestamp() THEN
        RAISE EXCEPTION 'Invitation expired';
    END IF;

    -- Create participant
    INSERT INTO public.participants (
        participant_code,
        device_token_hash,
        active
    )
    VALUES (
        v_invite.participant_code,
        p_device_token_hash,
        true
    )
    RETURNING id INTO v_participant_id;

    -- Mark invitation as redeemed
    UPDATE public.participant_invites
    SET
        used_at = clock_timestamp(),
        participant_id = v_participant_id
    WHERE id = v_invite.id;

    -- Return registration result
    RETURN jsonb_build_object(
        'ok', true,
        'participant_id', v_participant_id,
        'participant_code', v_invite.participant_code
    );
END;
$function$;

-- ============================================================================
-- 4. Ownership, Row-Level Security, and Role Privileges
-- ============================================================================

ALTER TABLE public.participants OWNER TO postgres;
ALTER TABLE public.participant_invites OWNER TO postgres;
ALTER TABLE public.daily_records OWNER TO postgres;

ALTER TABLE public.participants
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.participant_invites
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.daily_records
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.participants
    NO FORCE ROW LEVEL SECURITY;

ALTER TABLE public.participant_invites
    NO FORCE ROW LEVEL SECURITY;

ALTER TABLE public.daily_records
    NO FORCE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE
    public.participants,
    public.participant_invites,
    public.daily_records
FROM PUBLIC, anon, authenticated, service_role;

GRANT SELECT, INSERT, UPDATE, DELETE,
      TRUNCATE, REFERENCES, TRIGGER
ON TABLE
    public.participants,
    public.participant_invites,
    public.daily_records
TO service_role;

ALTER FUNCTION public.register_participant(text, text)
    OWNER TO postgres;

REVOKE ALL ON FUNCTION
    public.register_participant(text, text)
FROM PUBLIC, anon, authenticated, service_role;

GRANT EXECUTE ON FUNCTION
    public.register_participant(text, text)
TO service_role;
