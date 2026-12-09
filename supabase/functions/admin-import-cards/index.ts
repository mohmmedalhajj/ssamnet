import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

interface ImportRow {
  card_number: string;
  card_pin?: string;
  serial_number?: string;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return Response.json({ error: "METHOD_NOT_ALLOWED" }, { status: 405, headers: corsHeaders });
  }

  const authHeader = req.headers.get("Authorization");
  if (!authHeader?.startsWith("Bearer ")) {
    return Response.json({ error: "UNAUTHORIZED" }, { status: 401, headers: corsHeaders });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const clientKey =
    Deno.env.get("SUPABASE_PUBLISHABLE_KEY") ??
    Deno.env.get("SUPABASE_ANON_KEY") ??
    req.headers.get("apikey") ??
    "";
  const serviceKey =
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ??
    Deno.env.get("SUPABASE_SECRET_KEY") ??
    "";

  const userClient = createClient(supabaseUrl, clientKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const adminClient = createClient(supabaseUrl, serviceKey);

  const { data: { user } } = await userClient.auth.getUser();
  if (!user) {
    return Response.json({ error: "UNAUTHORIZED" }, { status: 401, headers: corsHeaders });
  }

  const { network_id, package_id, file_name, rows } = await req.json() as {
    network_id: string;
    package_id: string;
    file_name: string;
    rows: ImportRow[];
  };

  const { data: allowed } = await userClient.rpc("has_permission", {
    p_user_id: user.id,
    p_section: "inventory",
    p_action: "import",
    p_network_id: network_id,
  });

  if (!allowed) {
    return Response.json({ error: "FORBIDDEN" }, { status: 403, headers: corsHeaders });
  }

  const { data: pkg } = await adminClient
    .from("card_packages")
    .select("id")
    .eq("id", package_id)
    .eq("network_id", network_id)
    .single();

  if (!pkg) {
    return Response.json({ error: "PACKAGE_NETWORK_MISMATCH" }, { status: 400, headers: corsHeaders });
  }

  const seenInFile = new Set<string>();
  const validRows: ImportRow[] = [];
  const rejected: Array<{ index: number; reason: string }> = [];

  for (let i = 0; i < (rows ?? []).length; i++) {
    const rawNum = String(rows[i].card_number ?? "").trim();
    if (!rawNum) {
      rejected.push({ index: i + 1, reason: "صف فارغ" });
      continue;
    }
    if (/[eE][+-]?\d+/.test(rawNum) || rawNum.includes(".")) {
      rejected.push({ index: i + 1, reason: "صيغة علمية أو عشرية مرفوضة" });
      continue;
    }
    if (rawNum.length < 4 || rawNum.length > 64) {
      rejected.push({ index: i + 1, reason: "طول رقم الكرت غير صالح" });
      continue;
    }
    if (seenInFile.has(rawNum)) {
      rejected.push({ index: i + 1, reason: "مكرر داخل الملف" });
      continue;
    }
    seenInFile.add(rawNum);
    validRows.push({
      card_number: rawNum,
      card_pin: rows[i].card_pin?.trim() || undefined,
      serial_number: rows[i].serial_number?.trim() || undefined,
    });
  }

  const candidateNumbers = validRows.map((r) => r.card_number);
  const { data: existing } = candidateNumbers.length > 0
    ? await adminClient
        .from("inventory_cards")
        .select("card_number")
        .eq("network_id", network_id)
        .in("card_number", candidateNumbers)
    : { data: [] };

  const existingSet = new Set((existing ?? []).map((e) => e.card_number));
  const toInsert = validRows.filter((r) => !existingSet.has(r.card_number));
  const duplicateDbCount = validRows.length - toInsert.length;

  const { data: batch } = await adminClient
    .from("import_batches")
    .insert({
      network_id,
      package_id,
      file_name: String(file_name).slice(0, 120),
      imported_by: user.id,
      total_rows: rows.length,
      accepted_rows: toInsert.length,
      rejected_rows: rejected.length + duplicateDbCount,
    })
    .select("id")
    .single();

  if (toInsert.length > 0 && batch) {
    await adminClient.from("inventory_cards").insert(
      toInsert.map((r) => ({
        network_id,
        package_id,
        batch_id: batch.id,
        card_number: r.card_number,
        card_pin: r.card_pin ?? null,
        serial_number: r.serial_number ?? null,
        status: "available",
      })),
    );
  }

  await adminClient.from("audit_logs").insert({
    actor_id: user.id,
    actor_role: "staff",
    network_id,
    section: "inventory",
    action: "import",
    target_type: "import_batch",
    target_id: batch?.id ?? "none",
    result: "success",
    details_json: {
      accepted: toInsert.length,
      rejected: rejected.length + duplicateDbCount,
    },
  });

  return Response.json(
    {
      batch_id: batch?.id,
      accepted: toInsert.length,
      rejected_count: rejected.length + duplicateDbCount,
      rejected_reasons: rejected.slice(0, 20),
    },
    { status: 200, headers: corsHeaders },
  );
});
