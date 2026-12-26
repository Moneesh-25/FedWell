import { createClient } from "npm:@supabase/supabase-js@2";

export interface DailyRecordsDbClient {
  from(table: "participants"): {
    select(columns: string): {
      eq(col: string, val: unknown): {
        eq(col: string, val: unknown): {
          maybeSingle(): Promise<{
            data: { id: string } | null;
            error: unknown;
          }>;
        };
      };
    };
  };
  from(table: "daily_records"): {
    upsert(
      values: Record<string, unknown>[],
      options: { onConflict: string; defaultToNull: boolean },
    ): Promise<{ error: { message?: string } | null }>;
  };
}

let cachedDb: DailyRecordsDbClient | null = null;

function getDb(): DailyRecordsDbClient {
  if (cachedDb) return cachedDb;
  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  cachedDb = createClient(supabaseUrl, serviceKey) as unknown as DailyRecordsDbClient;
  return cachedDb;
}

// Device token hashing
async function sha256(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);

  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

// Questionnaire score validation: supports finite decimal and legacy integer scores in [1, 5], or null
export function validScore(value: unknown): boolean {
  return value === null ||
    (typeof value === "number" &&
      Number.isFinite(value) &&
      value >= 1 &&
      value <= 5);
}

// Optional integer feature validation
export function validInteger(
  value: unknown,
  max = 2147483647,
): boolean {
  return value === undefined ||
    value === null ||
    (typeof value === "number" &&
      Number.isInteger(value) &&
      value >= 0 &&
      value <= max);
}

// Optional decimal feature validation
export function validDecimal(
  value: unknown,
  max = 86400,
): boolean {
  return value === undefined ||
    value === null ||
    (typeof value === "number" &&
      Number.isFinite(value) &&
      value >= 0 &&
      value <= max);
}

const featureFields = [
  "unlock_count",
  "app_open_count",
  "app_switch_count",
  "unique_apps_used",
  "session_count",
  "average_session_seconds",
  "longest_session_seconds",
  "short_session_count",
  "average_session_gap_seconds",
  "night_usage_minutes",
] as const;

export function prepareValidatedRows(
  records: unknown,
  participantId: string,
): { ok: true; rows: Record<string, unknown>[] } | { ok: false; error: string } {
  if (
    !Array.isArray(records) ||
    records.length < 1 ||
    records.length > 50
  ) {
    return { ok: false, error: "Send between 1 and 50 records" };
  }

  const rows: Record<string, unknown>[] = [];
  const dates = new Set<string>();

  // Validate every record before writing
  for (const r of records) {
    if (!r || typeof r !== "object" || Array.isArray(r)) {
      return { ok: false, error: "Invalid record" };
    }

    const rec = r as Record<string, unknown>;

    // Existing fields
    if (
      typeof rec.record_key !== "string" ||
      rec.record_key.length < 1 ||
      rec.record_key.length > 100 ||

      typeof rec.local_date !== "string" ||
      !/^\d{4}-\d{2}-\d{2}$/.test(rec.local_date) ||

      !Number.isInteger(rec.total_screen_minutes) ||
      Number(rec.total_screen_minutes) < 0 ||
      Number(rec.total_screen_minutes) > 1440 ||

      typeof rec.timezone !== "string" ||
      rec.timezone.length < 1 ||
      rec.timezone.length > 64 ||

      !validScore(rec.habitual_checking_score) ||
      !validScore(rec.perceived_overuse_score) ||
      !validScore(rec.state_fomo_score) ||

      (rec.intervention_type !== null &&
        rec.intervention_type !== undefined &&
        typeof rec.intervention_type !== "string") ||

      (rec.intervention_followed !== null &&
        rec.intervention_followed !== undefined &&
        typeof rec.intervention_followed !== "boolean") ||

      !rec.app_usage ||
      typeof rec.app_usage !== "object" ||
      Array.isArray(rec.app_usage)
    ) {
      return { ok: false, error: "Invalid record fields" };
    }

    // Prevent duplicate dates in the same request
    if (dates.has(rec.local_date)) {
      return { ok: false, error: "Duplicate local_date in request" };
    }

    dates.add(rec.local_date);

    // Validate behavioural and session features
    if (
      !validInteger(rec.unlock_count) ||
      !validInteger(rec.app_open_count) ||
      !validInteger(rec.app_switch_count) ||
      !validInteger(rec.unique_apps_used) ||
      !validInteger(rec.session_count) ||
      !validDecimal(rec.average_session_seconds) ||
      !validInteger(rec.longest_session_seconds, 86400) ||
      !validInteger(rec.short_session_count) ||
      !validDecimal(rec.average_session_gap_seconds) ||
      !validInteger(rec.night_usage_minutes, 420)
    ) {
      return { ok: false, error: "Invalid behavioural feature values" };
    }

    // Prepare database record
    const row: Record<string, unknown> = {
      participant_id: participantId,
      record_key: rec.record_key,
      local_date: rec.local_date,
      timezone: rec.timezone,
      total_screen_minutes: rec.total_screen_minutes,
      app_usage: rec.app_usage,

      habitual_checking_score: rec.habitual_checking_score,
      perceived_overuse_score: rec.perceived_overuse_score,
      state_fomo_score: rec.state_fomo_score,

      intervention_type: rec.intervention_type ?? null,
      intervention_followed: rec.intervention_followed ?? null,
    };

    // Include new features only when supplied
    for (const field of featureFields) {
      if (rec[field] !== undefined) {
        row[field] = rec[field];
      }
    }

    rows.push(row);
  }

  return { ok: true, rows };
}

export async function handleUploadRequest(
  req: Request,
  db: DailyRecordsDbClient = getDb(),
): Promise<Response> {
  // Accept POST requests only
  if (req.method !== "POST") {
    return Response.json(
      { error: "POST required" },
      { status: 405 },
    );
  }

  // Authenticate participant
  const token = req.headers.get("x-device-token");

  if (!token || token.length < 32 || token.length > 256) {
    return Response.json(
      { error: "Invalid device token" },
      { status: 401 },
    );
  }

  const { data: participant, error: lookupError } = await db
    .from("participants")
    .select("id")
    .eq("device_token_hash", await sha256(token))
    .eq("active", true)
    .maybeSingle();

  if (lookupError || !participant) {
    return Response.json(
      { error: "Unauthorized device" },
      { status: 401 },
    );
  }

  // Parse request
  let body: { records?: Record<string, unknown>[] };

  try {
    body = await req.json();
  } catch {
    return Response.json(
      { error: "Invalid JSON" },
      { status: 400 },
    );
  }

  const validated = prepareValidatedRows(body?.records, participant.id);
  if (!validated.ok) {
    return Response.json(
      { error: validated.error },
      { status: 400 },
    );
  }

  // Group records by supplied fields so older clients
  // do not overwrite omitted behavioural measurements.
  const groups = new Map<string, Record<string, unknown>[]>();

  for (const row of validated.rows) {
    const key = Object.keys(row).sort().join(",");

    if (!groups.has(key)) {
      groups.set(key, []);
    }

    groups.get(key)!.push(row);
  }

  let accepted = 0;

  for (const group of groups.values()) {
    const { error: insertError } = await db
      .from("daily_records")
      .upsert(group, {
        onConflict: "participant_id,local_date",
        defaultToNull: false,
      });

    if (insertError) {
      console.error("Database write failed:", insertError.message);

      return Response.json(
        {
          error: "Database write failed",
          accepted,
        },
        { status: 500 },
      );
    }

    accepted += group.length;
  }

  return Response.json({
    ok: true,
    accepted,
  });
}

if (
  typeof Deno !== "undefined" &&
  typeof Deno.serve === "function" &&
  Deno.env.get("FEDWELL_DISABLE_SERVE") !== "1"
) {
  Deno.serve((req: Request) => handleUploadRequest(req));
}
