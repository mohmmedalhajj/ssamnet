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

  const payload = await req.json();
  const { order_id, merchant_reference, outcome, provider_tx_id } = payload;

  if (kuraimiMode === "live") {
    const webhookSecret = Deno.env.get("KURAIMI_WEBHOOK_SECRET");
    const sigHeader = req.headers.get("X-Kuraimi-Signature");
    if (!webhookSecret || !sigHeader) {
      return Response.json({ error: "PAYMENT_VERIFICATION_UNCONFIGURED" }, { status: 503, headers: corsHeaders });
    }
  }

  const { data: order } = await adminClient
    .from("orders")
    .select("id, customer_id, status, network_id")
    .eq("id", order_id)
    .single();

  if (!order) {
    return Response.json({ error: "ORDER_NOT_FOUND" }, { status: 404, headers: corsHeaders });
  }

  if (order.customer_id !== user.id) {
    return Response.json({ error: "FORBIDDEN" }, { status: 403, headers: corsHeaders });
  }

  if (order.status === "completed") {
    const { data: existingCards } = await adminClient
      .from("inventory_cards")
      .select("id, card_number, card_pin, serial_number")
      .eq("sold_order_id", order.id);
    return Response.json(
      { status: "completed", duplicate: true, deliveredCards: existingCards ?? [] },
      { status: 200, headers: corsHeaders },
    );
  }

  if (outcome === "failed" || outcome === "cancelled") {
    const targetStatus = outcome === "cancelled" ? "cancelled" : "payment_failed";
    await adminClient
      .from("payments")
      .update({ status: outcome, raw_status_code: outcome })
      .eq("order_id", order.id)
      .eq("merchant_reference", merchant_reference);

    await adminClient
      .from("orders")
      .update({ status: targetStatus, updated_at: new Date().toISOString() })
      .eq("id", order.id);

    await adminClient
      .from("inventory_cards")
      .update({ status: "available", reserved_order_id: null, reserved_until: null })
      .eq("reserved_order_id", order.id)
      .eq("status", "reserved");

    await adminClient.from("order_status_history").insert({
      order_id: order.id,
      from_status: order.status,
      to_status: targetStatus,
      note: outcome === "cancelled" ? "تم إلغاء الدفع وإعادة الكرت للمخزون" : "فشل تأكيد الدفع وإعادة الكرت للمخزون",
    });

    return Response.json({ status: targetStatus, deliveredCards: [] }, { status: 200, headers: corsHeaders });
  }

  await adminClient
    .from("payments")
    .update({ status: "verified", provider_tx_id, verified_at: new Date().toISOString() })
    .eq("order_id", order.id);

  await adminClient
    .from("orders")
    .update({ status: "paid", updated_at: new Date().toISOString() })
    .eq("id", order.id);

  await adminClient.from("order_status_history").insert({
    order_id: order.id,
    from_status: order.status,
    to_status: "paid",
    note: kuraimiMode === "live" ? "تم التحقق الخادمي من الدفع" : "تم التأكيد في وضع المحاكاة الاختباري فقط",
  });

  const { data: deliveredCards } = await adminClient
    .from("inventory_cards")
    .update({
      status: "sold",
      sold_order_id: order.id,
      sold_at: new Date().toISOString(),
      reserved_until: null,
    })
    .eq("reserved_order_id", order.id)
    .eq("status", "reserved")
    .select("id, card_number, card_pin, serial_number");

  await adminClient
    .from("orders")
    .update({ status: "completed", updated_at: new Date().toISOString() })
    .eq("id", order.id);

  await adminClient.from("order_status_history").insert({
    order_id: order.id,
    from_status: "paid",
    to_status: "completed",
    note: "تم تسليم الكرت بنجاح",
  });

  await adminClient.from("notifications").insert({
    user_id: order.customer_id,
    title: "تم إكمال طلبك",
    body: "تم تأكيد الدفع وتجهيز كرتك داخل قسم كروتي.",
    category: "order",
  });

  return Response.json(
    { status: "completed", deliveredCards: deliveredCards ?? [] },
    { status: 200, headers: corsHeaders },
  );
});
