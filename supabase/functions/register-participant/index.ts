import { createClient } from "npm:@supabase/supabase-js@2";

function jsonResponse(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json",
      "Cache-Control": "no-store",
    },
  });
}

async function sha256(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const hash = await crypto.subtle.digest("SHA-256", bytes);

  return Array.from(new Uint8Array(hash))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function generateDeviceToken(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(32));

  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

Deno.serve(async (req) => {
  if (req.method !== "POST") {
    return jsonResponse({
      ok: false,
      error: "Method not allowed",
    }, 405);
  }

  try {
    let body;

    try {
      body = await req.json();
    } catch {
      return jsonResponse({
        ok: false,
        error: "Invalid JSON",
      }, 400);
    }

    const inviteCode = body?.invite_code;

    if (
      typeof inviteCode !== "string" ||
      !/^[0-9a-f]{64}$/.test(inviteCode.trim())
    ) {
      return jsonResponse({
        ok: false,
        error: "Invalid invitation format",
      }, 400);
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL");
    const serviceRoleKey = Deno.env.get(
      "SUPABASE_SERVICE_ROLE_KEY"
    );

    if (!supabaseUrl || !serviceRoleKey) {
      return jsonResponse({
        ok: false,
        error: "Server configuration error",
      }, 500);
    }

    const supabase = createClient(
      supabaseUrl,
      serviceRoleKey,
      {
        auth: {
          persistSession: false,
          autoRefreshToken: false,
        },
      }
    );

    // Generate unique device credentials
    const deviceToken = generateDeviceToken();

    // Hash credentials before database storage
    const inviteHash = await sha256(inviteCode.trim());
    const deviceTokenHash = await sha256(deviceToken);

    // Execute atomic registration
    const { data, error } = await supabase.rpc(
      "register_participant",
      {
        p_invite_code_hash: inviteHash,
        p_device_token_hash: deviceTokenHash,
      }
    );

    if (error) {
      const expectedErrors = [
        "Invalid invitation",
        "Invitation already used",
        "Invitation expired",
        "Invalid registration credentials",
      ];

      if (expectedErrors.includes(error.message)) {
        return jsonResponse({
          ok: false,
          error: "Invitation invalid, expired or already used",
        }, 400);
      }

      console.error("Registration failed:", error.code);

      return jsonResponse({
        ok: false,
        error: "Registration failed",
      }, 500);
    }

    if (!data?.ok) {
      return jsonResponse({
        ok: false,
        error: "Registration failed",
      }, 500);
    }

    return jsonResponse({
      ok: true,
      participant_id: data.participant_id,
      participant_code: data.participant_code,
      device_token: deviceToken,
    }, 201);

  } catch {
    console.error("Unexpected registration error");

    return jsonResponse({
      ok: false,
      error: "Internal server error",
    }, 500);
  }
});
