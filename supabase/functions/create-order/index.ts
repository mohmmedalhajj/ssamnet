import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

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
  const kuraimiMode = Deno.env.get("KURAIMI_MODE") ?? "sandbox";

  const userClient = createClient(supabaseUrl, clientKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const adminClient = createClient(supabaseUrl, serviceKey);

  const { data: { user }, error: userErr } = await userClient.auth.getUser();
  if (userErr || !user) {
    return Response.json({ error: "INVALID_SESSION" }, { status: 401, headers: corsHeaders });
  }

  const body = await req.json();
  const { network_id, package_id, quantity, idempotency_key } = body;

  if (!network_id || !package_id || !idempotency_key) {
    return Response.json({ error: "MISSING_REQUIRED_FIELDS" }, { status: 400, headers: corsHeaders });
  }

  // Atomic stock reservation using caller JWT
  const { data: orderId, error: rpcErr } = await userClient.rpc("create_order_atomic", {
    p_network_id: network_id,
    p_package_id: package_id,
    p_quantity: Number(quantity ?? 1),
    p_idempotency_key: String(idempotency_key),
  });

  if (rpcErr || !orderId) {
    return Response.json({ error: rpcErr?.message ?? "ORDER_FAILED" }, { status: 409, headers: corsHeaders });
  }

  const { data: order } = await adminClient
    .from("orders")
    .select("id, order_number, total_amount, currency")
    .eq("id", orderId)
    .single();

  if (!order) {
    return Response.json({ error: "ORDER_LOOKUP_FAILED" }, { status: 500, headers: corsHeaders });
  }

  if (kuraimiMode === "live") {
    const merchantCode = Deno.env.get("KURAIMI_MERCHANT_CODE");
    const merchantSecret = Deno.env.get("KURAIMI_SECRET_KEY");
    if (!merchantCode || !merchantSecret) {
      return Response.json(
        { error: "KURAIMI_MERCHANT_CREDENTIALS_MISSING" },
        { status: 503, headers: corsHeaders },
      );
    }
  }

  const merchantRef = `KRM-${order.order_number}`;
  await adminClient.from("payments").upsert({
    order_id: order.id,
    provider: kuraimiMode === "live" ? "kuraimi_live" : "kuraimi_sandbox",
    merchant_reference: merchantRef,
    amount: order.total_amount,
    currency: order.currency,
    status: "initiated",
    idempotency_key: `pay-${idempotency_key}`,
  }, { onConflict: "idempotency_key" });

  return Response.json(
    {
      order_id: order.id,
      order_number: order.order_number,
      amount: order.total_amount,
      currency: order.currency,
      payment_mode: kuraimiMode,
      merchant_reference: merchantRef,
    },
    { status: 200, headers: corsHeaders },
  );
});
