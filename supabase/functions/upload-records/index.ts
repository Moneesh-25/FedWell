import { createClient } from "npm:@supabase/supabase-js@2";

const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;

const db = createClient(supabaseUrl, serviceKey);

// Device token hashing
async function sha256(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);

  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

// Questionnaire score validation
function validScore(value: unknown): boolean {
  return value === null ||
    (Number.isInteger(value) &&
      Number(value) >= 1 &&
      Number(value) <= 5);
}

// Optional integer feature validation
function validInteger(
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
function validDecimal(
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

Deno.serve(async (req: Request) => {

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

  const records = body?.records;

  if (
    !Array.isArray(records) ||
    records.length < 1 ||
    records.length > 50
  ) {
    return Response.json(
      { error: "Send between 1 and 50 records" },
      { status: 400 },
    );
  }

  const rows: Record<string, unknown>[] = [];
  const dates = new Set<string>();

  // Validate every record before writing
  for (const r of records) {

    if (!r || typeof r !== "object" || Array.isArray(r)) {
      return Response.json(
        { error: "Invalid record" },
        { status: 400 },
      );
    }

    // Existing fields
    if (
      typeof r.record_key !== "string" ||
      r.record_key.length < 1 ||
      r.record_key.length > 100 ||

      typeof r.local_date !== "string" ||
      !/^\d{4}-\d{2}-\d{2}$/.test(r.local_date) ||

      !Number.isInteger(r.total_screen_minutes) ||
      Number(r.total_screen_minutes) < 0 ||
      Number(r.total_screen_minutes) > 1440 ||

      typeof r.timezone !== "string" ||
      r.timezone.length < 1 ||
      r.timezone.length > 64 ||

      !validScore(r.habitual_checking_score) ||
      !validScore(r.perceived_overuse_score) ||
      !validScore(r.state_fomo_score) ||

      (r.intervention_type !== null &&
        r.intervention_type !== undefined &&
        typeof r.intervention_type !== "string") ||

      (r.intervention_followed !== null &&
        r.intervention_followed !== undefined &&
        typeof r.intervention_followed !== "boolean") ||

      !r.app_usage ||
      typeof r.app_usage !== "object" ||
      Array.isArray(r.app_usage)
    ) {
      return Response.json(
        { error: "Invalid record fields" },
        { status: 400 },
      );
    }

    // Prevent duplicate dates in the same request
    if (dates.has(r.local_date)) {
      return Response.json(
        { error: "Duplicate local_date in request" },
        { status: 400 },
      );
    }

    dates.add(r.local_date);

    // Validate new behavioural and session features
    if (
      !validInteger(r.unlock_count) ||
      !validInteger(r.app_open_count) ||
      !validInteger(r.app_switch_count) ||
      !validInteger(r.unique_apps_used) ||
      !validInteger(r.session_count) ||
      !validDecimal(r.average_session_seconds) ||
      !validInteger(r.longest_session_seconds, 86400) ||
      !validInteger(r.short_session_count) ||
      !validDecimal(r.average_session_gap_seconds) ||
      !validInteger(r.night_usage_minutes, 420)
    ) {
      return Response.json(
        { error: "Invalid behavioural feature values" },
        { status: 400 },
      );
    }

    // Prepare database record
    const row: Record<string, unknown> = {
      participant_id: participant.id,
      record_key: r.record_key,
      local_date: r.local_date,
      timezone: r.timezone,
      total_screen_minutes: r.total_screen_minutes,
      app_usage: r.app_usage,

      habitual_checking_score: r.habitual_checking_score,
      perceived_overuse_score: r.perceived_overuse_score,
      state_fomo_score: r.state_fomo_score,

      intervention_type: r.intervention_type ?? null,
      intervention_followed: r.intervention_followed ?? null,
    };

    // Include new features only when supplied
    for (const field of featureFields) {
      if (r[field] !== undefined) {
        row[field] = r[field];
      }
    }

    rows.push(row);
  }

  // Group records by supplied fields so older clients
  // do not overwrite omitted behavioural measurements.
  const groups = new Map<string, Record<string, unknown>[]>();

  for (const row of rows) {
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
});