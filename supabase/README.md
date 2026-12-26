# FedWell Supabase Backend

This directory contains the reproducible backend backup for the **FedWell (Federated Wellbeing)** Android research prototype.

> **Baseline & Schema History Notice:** [20261214000000_fedwell_baseline.sql](schema/20261214000000_fedwell_baseline.sql) is the preserved, unmodified historical baseline snapshot retrieved on **14 December 2026** (which declared questionnaire scores as `integer` and omitted `public.ml_dataset`). [20261225000000_questionnaire_decimal_scores.sql](schema/20261225000000_questionnaire_decimal_scores.sql) records the subsequent production migration converting the three questionnaire score columns to `numeric(5,4)` and recreating the 16-column `public.ml_dataset` view. Both files live under `supabase/schema/` (not `supabase/migrations/`) so they are not executed automatically.

> **Deployment & Production Warning:** **Do NOT apply** either script to the existing production Supabase database (the decimal score migration has already been applied manually and verified). Automatic production deployment remains disabled in the Supabase dashboard. Always deploy the updated `upload-records` Edge Function (accepting fractional scores in `[1, 5]`) alongside/after verifying the `numeric(5,4)` column migration.

---

## 1. Backend Architecture

FedWell currently operates a centralized data-collection backend built on **Supabase PostgreSQL** and **Supabase Edge Functions** (Deno runtime):

1. **Enrollment (`register-participant`)**: Accepts a single-use 64-character lowercase hexadecimal invitation code, hashes it with SHA-256, generates a 256-bit random device token, and calls the atomic `public.register_participant` PostgreSQL RPC to enroll a participant and issue credentials.
2. **Telemetry Ingestion (`upload-records`)**: Authenticates daily uploads using the `x-device-token` header, hashes the token with SHA-256, verifies an active participant in `public.participants`, validates all fields, and performs `(participant_id, local_date)` upserts into `public.daily_records`.
3. **Database Isolation**: Direct table access from `PUBLIC`, `anon`, and `authenticated` roles is revoked; Row-Level Security (RLS) is enabled with zero client policies so only `service_role` (inside Edge Functions) can read or write application tables.

---

## 2. Directory Structure

```text
supabase/
├── README.md
├── config.toml
├── functions/
│   ├── register-participant/
│   │   └── index.ts
│   └── upload-records/
│       ├── deno.json
│       └── index.ts
├── migrations/          (empty; reserved for future reconciled incremental migrations)
└── schema/
    ├── 20261214000000_fedwell_baseline.sql
    └── 20261225000000_questionnaire_decimal_scores.sql
```

---

## 3. Database Tables and Columns (3 Tables, 35 Columns)

### 3.1 `public.participants` (5 columns)

Stores enrolled participant identities and SHA-256 hashed device credentials.

| Column | Type | Nullable | Default | Purpose |
|---|---|---|---|---|
| `id` | `uuid` | No | `gen_random_uuid()` | Primary participant UUID |
| `participant_code` | `text` | No | — | Human-readable study participant code (e.g., `FW-TEST-002`) |
| `device_token_hash` | `text` | No | — | SHA-256 hex digest of the participant's bearer device token |
| `created_at` | `timestamptz` | No | `now()` | Enrollment timestamp (UTC) |
| `active` | `boolean` | No | `true` | Whether the participant is permitted to upload records |

### 3.2 `public.participant_invites` (7 columns)

Stores single-use, expiring participant invitation hashes and redemption state.

| Column | Type | Nullable | Default | Purpose |
|---|---|---|---|---|
| `id` | `uuid` | No | `gen_random_uuid()` | Primary invitation UUID |
| `participant_code` | `text` | No | — | Target participant code assigned upon redemption |
| `invite_code_hash` | `text` | No | — | 64-character SHA-256 hex digest of the invitation code |
| `created_at` | `timestamptz` | No | `now()` | Invitation creation timestamp |
| `expires_at` | `timestamptz` | No | `now() + INTERVAL '7 days'` | Expiration timestamp (must exceed `created_at`) |
| `used_at` | `timestamptz` | Yes | `NULL` | Timestamp when the invitation was redeemed |
| `participant_id` | `uuid` | Yes | `NULL` | Foreign key to the enrolled `public.participants(id)` |

### 3.3 `public.daily_records` (23 columns)

Stores one daily snapshot per participant per local calendar date, combining screen time, app usage, questionnaire scores, and behavioural/session features.

| Column | Type | Nullable | Default | Purpose |
|---|---|---|---|---|
| `id` | `uuid` | No | `gen_random_uuid()` | Primary record UUID |
| `participant_id` | `uuid` | No | — | Foreign key referencing `public.participants(id)` |
| `record_key` | `text` | No | — | Client-supplied daily record identifier (e.g., `daily-YYYY-MM-DD`) |
| `local_date` | `date` | No | — | Participant's local calendar date |
| `timezone` | `text` | No | `'Asia/Kolkata'` | IANA timezone ID reported by the client |
| `total_screen_minutes` | `integer` | No | — | Total daily foreground screen time in minutes (`>= 0`) |
| `app_usage` | `jsonb` | No | `'{}'::jsonb` | Map of package names to foreground usage minutes |
| `habitual_checking_score` | `numeric(5,4)` *(migrated from `integer`)* | Yes | `NULL` | Unrounded Habitual Checking score (`1..5`, 4 decimal places) |
| `perceived_overuse_score` | `numeric(5,4)` *(migrated from `integer`)* | Yes | `NULL` | Unrounded Perceived Overuse score (`1..5`, 4 decimal places) |
| `state_fomo_score` | `numeric(5,4)` *(migrated from `integer`)* | Yes | `NULL` | Unrounded State FoMO score (`1..5`, 4 decimal places) |
| `intervention_type` | `text` | Yes | `NULL` | Placeholder for future intervention identifier |
| `intervention_followed` | `boolean` | Yes | `NULL` | Placeholder for future intervention adherence flag |
| `created_at` | `timestamptz` | No | `now()` | Record creation timestamp |
| `unlock_count` | `integer` | Yes | `NULL` | Daily device unlock count (`>= 0`) |
| `app_open_count` | `integer` | Yes | `NULL` | Daily app opening count (`>= 0`) |
| `app_switch_count` | `integer` | Yes | `NULL` | Daily foreground app switching count (`>= 0`) |
| `unique_apps_used` | `integer` | Yes | `NULL` | Count of distinct launchable apps opened (`>= 0`) |
| `session_count` | `integer` | Yes | `NULL` | Count of unlocked interactive sessions (`>= 0`) |
| `average_session_seconds` | `double precision` | Yes | `NULL` | Mean unlocked session duration in seconds (`>= 0`) |
| `longest_session_seconds` | `integer` | Yes | `NULL` | Maximum unlocked session duration in seconds (`>= 0`) |
| `short_session_count` | `integer` | Yes | `NULL` | Count of sessions shorter than 60 seconds (`>= 0`) |
| `average_session_gap_seconds` | `double precision` | Yes | `NULL` | Mean inter-session gap in seconds (`>= 0`) |
| `night_usage_minutes` | `integer` | Yes | `NULL` | Unlocked usage during 23:00–06:00 local time (`0..420`) |

---

## 4. Constraints (27 Explicit Constraints) and Auto-Generated Indexes (8)

Excluding column-level `NOT NULL` declarations, the baseline defines **27 explicit table constraints**:

- **`public.participants` (2)**:
  - `participants_pkey` (`PRIMARY KEY (id)`)
  - `participants_participant_code_key` (`UNIQUE (participant_code)`)
- **`public.participant_invites` (8)**:
  - `participant_invites_pkey` (`PRIMARY KEY (id)`)
  - `participant_invites_participant_code_key` (`UNIQUE (participant_code)`)
  - `participant_invites_invite_code_hash_key` (`UNIQUE (invite_code_hash)`)
  - `participant_invites_participant_id_key` (`UNIQUE (participant_id)`)
  - `participant_invites_participant_id_fkey` (`FOREIGN KEY (participant_id) REFERENCES public.participants(id)`)
  - `participant_invites_invite_code_hash_check` (`CHECK (length(invite_code_hash) = 64)`)
  - `participant_invites_check` (`CHECK (expires_at > created_at)`)
  - `participant_invites_check1` (`CHECK ((used_at IS NULL AND participant_id IS NULL) OR (used_at IS NOT NULL AND participant_id IS NOT NULL))`)
- **`public.daily_records` (17)**:
  - `daily_records_pkey` (`PRIMARY KEY (id)`)
  - `daily_records_participant_id_fkey` (`FOREIGN KEY (participant_id) REFERENCES public.participants(id)`)
  - `daily_records_participant_id_local_date_key` (`UNIQUE (participant_id, local_date)`)
  - 14 `CHECK` constraints: `total_screen_minutes >= 0`, `habitual_checking_score BETWEEN 1 AND 5`, `perceived_overuse_score BETWEEN 1 AND 5`, `state_fomo_score BETWEEN 1 AND 5`, non-negative checks on `unlock_count`, `app_open_count`, `app_switch_count`, `unique_apps_used`, `session_count`, `average_session_seconds`, `longest_session_seconds`, `short_session_count`, `average_session_gap_seconds`, and `night_usage_minutes BETWEEN 0 AND 420`.

### Automatically Generated Unique B-Tree Indexes (8)

PostgreSQL automatically creates **8 unique B-tree indexes** backing the primary key and unique constraints above (not manually duplicated in SQL):

1. `participants_pkey` on `public.participants (id)`
2. `participants_participant_code_key` on `public.participants (participant_code)`
3. `participant_invites_pkey` on `public.participant_invites (id)`
4. `participant_invites_participant_code_key` on `public.participant_invites (participant_code)`
5. `participant_invites_invite_code_hash_key` on `public.participant_invites (invite_code_hash)`
6. `participant_invites_participant_id_key` on `public.participant_invites (participant_id)`
7. `daily_records_pkey` on `public.daily_records (id)`
8. `daily_records_participant_id_local_date_key` on `public.daily_records (participant_id, local_date)`

---

## 5. Registration RPC Workflow

`public.register_participant(p_invite_code_hash text, p_device_token_hash text)` returns `jsonb` (`LANGUAGE plpgsql`, `SECURITY INVOKER`, `SET search_path TO ''`):

1. Validates both `p_invite_code_hash` and `p_device_token_hash` match `^[0-9a-f]{64}$`.
2. Selects the matching row in `public.participant_invites` with `FOR UPDATE` row locking to prevent concurrent double redemption.
3. Rejects missing invitations (`Invalid invitation`), already-redeemed invitations (`Invitation already used`), and expired invitations (`expires_at <= clock_timestamp()`).
4. Inserts the new active participant into `public.participants` and captures `v_participant_id`.
5. Updates `public.participant_invites` with `used_at = clock_timestamp()` and `participant_id = v_participant_id`.
6. Returns `{ "ok": true, "participant_id": ..., "participant_code": ... }`.

---

## 6. Row-Level Security and Role Permissions

- **Ownership**: All three tables and `public.register_participant(text, text)` are owned by `postgres`.
- **RLS State**: Row-Level Security is **enabled** (`ENABLE ROW LEVEL SECURITY`) with `NO FORCE ROW LEVEL SECURITY` on all three tables. There are **zero RLS policies** and **zero user-defined triggers**.
- **Privileges**:
  - `REVOKE ALL` on all three tables and on `public.register_participant(text, text)` from `PUBLIC`, `anon`, `authenticated`, and `service_role`.
  - `GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER` on all three tables to `service_role`.
  - `GRANT EXECUTE` on `public.register_participant(text, text)` to `service_role` (with `postgres` retaining owner privileges).

---

## 7. Edge Functions, Environment Variables, and JWT Settings

### Authentication & Responsibilities

- **`register-participant`** (`POST` only):
  - Authenticates via a single-use 64-character lowercase hexadecimal `invite_code` in the request JSON.
  - Generates a 32-byte random `device_token` via `crypto.getRandomValues`, hashes both `invite_code` and `device_token` using SHA-256, executes `register_participant` RPC, and returns HTTP `201` with `Cache-Control: no-store`.
- **`upload-records`** (`POST` only):
  - Authenticates via the `x-device-token` HTTP header (`32..256` characters), computes its SHA-256 digest, and requires a matching `active = true` row in `public.participants`.
  - Accepts 1–50 records per request, rejects duplicate `local_date` entries in a batch, validates core fields and optional behavioural/session fields, groups rows by supplied field signature, and upserts on `(participant_id, local_date)` with `defaultToNull: false`.

### Environment Variable Dependencies

Both functions depend solely on Supabase-managed runtime environment variables (no secret values are stored in this repository):

- `SUPABASE_URL`
- `SUPABASE_SERVICE_ROLE_KEY`

### Verified JWT Settings

Both functions have JWT verification disabled (`verify_jwt = false`) in [config.toml](config.toml), visually verified in the production Supabase dashboard on **14 December 2026**, because participants do not authenticate with Supabase Auth JWTs (using single-use invitation codes and `x-device-token` instead).

---

## 8. PostgreSQL Extension Inventory

Observed production `pg_extension` inventory:

| Extension | Observed Version | Schema |
|---|---|---|
| `pg_stat_statements` | `1.11` | `extensions` |
| `pgcrypto` | `1.3` | `extensions` |
| `plpgsql` | `1.0` | `pg_catalog` |
| `supabase_vault` | `0.3.1` | `vault` |
| `uuid-ossp` | `1.1` | `extensions` |

The baseline migration includes `CREATE SCHEMA IF NOT EXISTS extensions;` and `CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions;` for the invitation-generation workflow without forcing specific versions or recreating Supabase-managed extensions.

---

## 9. Safe Restoration Instructions (Isolated Environment Only)

> **Warning:** Never run these steps against the live production database. This baseline must only be restored into an appropriate isolated, clean environment, and isolated restoration testing remains **pending** (not yet executed locally). Automatic production deployment is currently disabled, and any future incremental migrations must be reviewed and reconciled with the existing production database before deployment.

### Prerequisites

- A clean, isolated PostgreSQL or local/staging Supabase instance with standard Supabase roles (`postgres`, `anon`, `authenticated`, `service_role`) already provisioned.
- Edge Function runtime environment variables configured (`SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`).

### Steps for an Isolated Environment

1. Apply [20261214000000_fedwell_baseline.sql](schema/20261214000000_fedwell_baseline.sql) first to create the base tables, constraints, `register_participant` RPC, RLS, and role grants (via `psql -v ON_ERROR_STOP=1 -f supabase/schema/20261214000000_fedwell_baseline.sql`).
2. Apply [20261225000000_questionnaire_decimal_scores.sql](schema/20261225000000_questionnaire_decimal_scores.sql) next to upgrade the three questionnaire score columns to `numeric(5,4)` and create the 16-column `public.ml_dataset` view (`WITH (security_invoker = true)`, `postgres` ownership, and reproduced live `postgres`/`service_role` `ALL` privileges `{postgres=arwdDxtm/postgres,service_role=arwdDxtm/postgres}`). Note: when upgrading a pre-existing database that already had `public.ml_dataset`, `DROP VIEW IF EXISTS public.ml_dataset RESTRICT` removes and recreates the dependent view transactionally; on a clean restore right after step 1, `IF EXISTS` handles the baseline snapshot's omission of `ml_dataset` cleanly.
3. Deploy `register-participant` and `upload-records` (with finite `[1, 5]` decimal `validScore` support) to the isolated project with `verify_jwt = false` per [config.toml](config.toml). Note on deployment order: deploy the updated `upload-records` Edge Function before shipping Android builds that send fractional questionnaire scores, while maintaining backward compatibility for legacy integer clients.
4. Verify table counts, constraints, RLS state, `ml_dataset` columns, and RPC execution using synthetic test invitations before any participant enrollment.

---

## 10. Verified Multi-Device Synchronization Milestone

On **2026-12-11**, the common FedWell APK was tested across two physical Android devices (Google Pixel 10a as `FW-TEST-002` and Vivo as `FW-TEST-003`):

- Both devices redeemed independent single-use invitations via `register-participant`.
- Both devices uploaded same-day (`2026-12-11`) records to `public.daily_records` without record collisions, including all 11 numeric behavioural/session metrics and all 3 questionnaire scores.
- Credential persistence across application force-stop was verified on the Google Pixel 10a.

---

## 11. Known Limitations and Pending Improvements

The following known limitations are documented for Phase 4 tracking and have **not** been modified in this backup:

1. **Uppercase invitation validation mismatch**: `RegistrationManager.kt` permits uppercase hex (`^[0-9a-fA-F]{64}$`) without lowercasing, whereas `register-participant/index.ts` enforces lowercase hex (`/^[0-9a-f]{64}$/`), causing uppercase codes to fail with HTTP `400`.
2. **Duplicate synchronous feature extraction**: `MainActivity.kt` invokes `ScreenTimeHelper.getTodayScreenTimeData(context)` and then `BehaviouralFeatureExtractor.extractToday(context)` (which calls `ScreenTimeHelper.getTodayScreenTimeData(context)` again) synchronously on upload trigger.
3. **Missing individual `app_usage` value validation**: `upload-records/index.ts` verifies that `app_usage` is a non-null, non-array object, but does not validate individual package keys or minute values inside the JSON object.
4. **No `device_token_hash` index or uniqueness constraint**: `public.participants` currently lacks an explicit `UNIQUE` constraint or index on `device_token_hash`.
5. **Questionnaire item-level persistence & Edge Function sync**: Although `public.daily_records` and `upload-records` (`index.ts`) now support unrounded `numeric(5,4)` subscale scores, raw 9-item questionnaire responses (`q1..q9`) are not yet stored server-side, and live deployment of the updated `upload-records` function is required before shipping Android builds sending fractional scores.
6. **Least-privilege hardening for `public.ml_dataset`**: The live production `ml_dataset` view currently grants `ALL` privileges (`arwdDxtm`) to `service_role`, reproduced faithfully in `20261225000000_questionnaire_decimal_scores.sql`. Restricting `service_role` on `public.ml_dataset` to `SELECT` only is documented as a separate future hardening task.
6. **Partial-day snapshots**: Metrics reflect usage observed up to the moment of upload rather than guaranteed complete 24-hour day boundaries.
7. **Missing consent-based collection boundaries**: No server-side or client-side consent version tracking or granular collection toggles exist yet.
8. **Missing rate limiting**: Neither `register-participant` nor `upload-records` enforces IP, token, or invitation rate limiting or abuse protection.
9. **Missing stale-snapshot protection**: Same-day upserts unconditionally overwrite earlier values without checking monotonic timestamps or record freshness.
10. **Credential recovery and withdrawal workflow pending**: No administrator-controlled credential re-issuance, device replacement, or participant withdrawal/deletion workflow is implemented.
11. **Daylight saving time boundary handling**: A 25-hour DST fall-back day could cause `total_screen_minutes` (`> 1440`) or `night_usage_minutes` (`> 420`) to exceed backend check bounds.
12. **Database restoration testing pending**: Isolated restoration from `supabase/schema/20261214000000_fedwell_baseline.sql` into a clean environment remains pending and has not yet been executed against a live PostgreSQL instance.
13. **Full production dump outside scope**: Complete production `pg_dump` backups and participant data exports are outside this schema-only repository baseline.

Federated learning, differential privacy, personalized ML models, and behavioural drift detection remain planned future research stages and are not implemented.
