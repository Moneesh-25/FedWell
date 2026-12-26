import {
  assert,
  assertEquals,
  assertFalse,
} from "jsr:@std/assert@^1";

Deno.env.set("FEDWELL_DISABLE_SERVE", "1");

const {
  handleUploadRequest,
  prepareValidatedRows,
  validScore,
} = await import("./index.ts");

function baseRecord(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    record_key: "daily-2026-12-25",
    local_date: "2026-12-25",
    timezone: "Asia/Kolkata",
    total_screen_minutes: 120,
    app_usage: { "com.example.app": 60 },
    habitual_checking_score: 2.0,
    perceived_overuse_score: 2.3333,
    state_fomo_score: 3.3333,
    intervention_type: null,
    intervention_followed: null,
    unlock_count: 15,
    app_open_count: 30,
    app_switch_count: 20,
    unique_apps_used: 8,
    session_count: 10,
    average_session_seconds: 720.0,
    longest_session_seconds: 1500,
    short_session_count: 3,
    average_session_gap_seconds: 300.0,
    night_usage_minutes: 20,
    ...overrides,
  };
}

Deno.test("validScore accepts finite decimal, legacy integer, and null within [1, 5]", () => {
  for (const ok of [1, 2, 5, 1.0, 2.0, 2.3333, 3.3333, 3.6667, 4.6667, 5.0, null]) {
    assert(validScore(ok), `Expected validScore(${String(ok)}) to be true`);
  }
});

Deno.test("validScore rejects out-of-range numbers, non-finite values, and non-numeric types", () => {
  for (
    const bad of [
      0,
      0.9999,
      5.0001,
      6,
      -2,
      Number.NaN,
      Number.POSITIVE_INFINITY,
      Number.NEGATIVE_INFINITY,
      "2.33",
      "3",
      true,
      false,
      undefined,
      {},
      [],
    ]
  ) {
    assertFalse(validScore(bad), `Expected validScore(${String(bad)}) to be false`);
  }
});

Deno.test("prepareValidatedRows and handleUploadRequest preserve fractional and legacy integer scores", async () => {
  const upsertedGroups: Record<string, unknown>[][] = [];
  const fakeDb = {
    from(table: string) {
      if (table === "participants") {
        return {
          select() {
            return {
              eq() {
                return {
                  eq() {
                    return {
                      maybeSingle() {
                        return Promise.resolve({
                          data: { id: "11111111-1111-4111-8111-111111111111" },
                          error: null,
                        });
                      },
                    };
                  },
                };
              },
            };
          },
        };
      }
      return {
        upsert(group: Record<string, unknown>[]) {
          upsertedGroups.push(group);
          return Promise.resolve({ error: null });
        },
      };
    },
  };

  // 1. Fractional record
  const reqFractional = new Request("https://example.invalid/upload-records", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-device-token": "a".repeat(64),
    },
    body: JSON.stringify({ records: [baseRecord()] }),
  });

  const resFractional = await handleUploadRequest(reqFractional, fakeDb as never);
  assertEquals(resFractional.status, 200);
  const bodyFractional = await resFractional.json();
  assertEquals(bodyFractional, { ok: true, accepted: 1 });
  assertEquals(upsertedGroups[0][0].habitual_checking_score, 2.0);
  assertEquals(upsertedGroups[0][0].perceived_overuse_score, 2.3333);
  assertEquals(upsertedGroups[0][0].state_fomo_score, 3.3333);

  // 2. Legacy integer client record
  const legacyResult = prepareValidatedRows(
    [
      baseRecord({
        habitual_checking_score: 2,
        perceived_overuse_score: 4,
        state_fomo_score: 5,
      }),
    ],
    "11111111-1111-4111-8111-111111111111",
  );
  assert(legacyResult.ok);
  if (legacyResult.ok) {
    assertEquals(legacyResult.rows[0].habitual_checking_score, 2);
    assertEquals(legacyResult.rows[0].perceived_overuse_score, 4);
    assertEquals(legacyResult.rows[0].state_fomo_score, 5);
  }
});

Deno.test("handleUploadRequest rejects missing, short, and mismatched/inactive device tokens with 401", async () => {
  let upsertCalled = false;
  const fakeDbNoMatch = {
    from(table: string) {
      if (table === "participants") {
        return {
          select() {
            return {
              eq() {
                return {
                  eq() {
                    return {
                      maybeSingle() {
                        return Promise.resolve({ data: null, error: null });
                      },
                    };
                  },
                };
              },
            };
          },
        };
      }
      return {
        upsert() {
          upsertCalled = true;
          return Promise.resolve({ error: null });
        },
      };
    },
  };

  // Missing header
  const missingRes = await handleUploadRequest(
    new Request("https://example.invalid/upload-records", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ records: [baseRecord()] }),
    }),
    fakeDbNoMatch as never,
  );
  assertEquals(missingRes.status, 401);

  // Too short token (< 32 chars)
  const shortRes = await handleUploadRequest(
    new Request("https://example.invalid/upload-records", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-device-token": "short-token",
      },
      body: JSON.stringify({ records: [baseRecord()] }),
    }),
    fakeDbNoMatch as never,
  );
  assertEquals(shortRes.status, 401);

  // Valid-length token that does not match an active participant
  const mismatchRes = await handleUploadRequest(
    new Request("https://example.invalid/upload-records", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-device-token": "b".repeat(64),
      },
      body: JSON.stringify({ records: [baseRecord()] }),
    }),
    fakeDbNoMatch as never,
  );
  assertEquals(mismatchRes.status, 401);
  assertFalse(upsertCalled, "upsert must never be called for unauthorized requests");
});
