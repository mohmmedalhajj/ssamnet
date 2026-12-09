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

  const userClient = createClient(supabaseUrl, clientKey, {
    global: { headers: { Authorization: authHeader } },
  });
  const adminClient = createClient(supabaseUrl, serviceKey);

  const { data: { user } } = await userClient.auth.getUser();
  if (!user) {
    return Response.json({ error: "UNAUTHORIZED" }, { status: 401, headers: corsHeaders });
  }

  const { target_user_id, role_id, network_id } = await req.json();

  if (target_user_id === user.id) {
    return Response.json({ error: "SELF_ESCALATION_FORBIDDEN" }, { status: 403, headers: corsHeaders });
  }

  const { data: canManage } = await userClient.rpc("has_permission", {
    p_user_id: user.id,
    p_section: "team",
    p_action: "edit",
    p_network_id: network_id ?? null,
  });

  if (!canManage) {
    await adminClient.from("audit_logs").insert({
      actor_id: user.id,
      actor_role: "staff",
      section: "team",
      action: "edit",
      target_type: "staff_assignment",
      target_id: String(target_user_id ?? "unknown"),
      result: "denied",
    });
    return Response.json({ error: "FORBIDDEN" }, { status: 403, headers: corsHeaders });
  }

  const { data: callerOwner } = await adminClient
    .from("staff_assignments")
    .select("roles!inner(is_owner)")
    .eq("user_id", user.id)
    .eq("is_active", true)
    .eq("roles.is_owner", true)
    .maybeSingle();

  if (!callerOwner) {
    const { data: targetPerms } = await adminClient
      .from("role_permissions")
      .select("permission_id")
      .eq("role_id", role_id);

    const { data: callerPerms } = await adminClient
      .from("staff_assignments")
      .select("role_id, roles!inner(role_permissions(permission_id))")
      .eq("user_id", user.id)
      .eq("is_active", true);

    const callerPermSet = new Set<string>();
    for (const row of callerPerms ?? []) {
      for (const rp of (row as { roles?: { role_permissions?: Array<{ permission_id: string }> } }).roles?.role_permissions ?? []) {
        callerPermSet.add(rp.permission_id);
      }
    }

    for (const tp of targetPerms ?? []) {
      if (!callerPermSet.has(tp.permission_id)) {
        return Response.json({ error: "CANNOT_GRANT_UNHELD_PERMISSION" }, { status: 403, headers: corsHeaders });
      }
    }
  }

  const { error: upsertErr } = await adminClient.from("staff_assignments").upsert({
    user_id: target_user_id,
    role_id,
    network_id: network_id ?? null,
    is_active: true,
    assigned_by: user.id,
  });

  await adminClient.from("audit_logs").insert({
    actor_id: user.id,
    actor_role: callerOwner ? "owner" : "staff",
    network_id: network_id ?? null,
    section: "team",
    action: "assign_role",
    target_type: "staff_assignment",
    target_id: String(target_user_id),
    result: upsertErr ? "failed" : "success",
    details_json: { role_id, network_id: network_id ?? "global" },
  });

  if (upsertErr) {
    return Response.json({ error: upsertErr.message }, { status: 400, headers: corsHeaders });
  }

  return Response.json({ status: "ok" }, { status: 200, headers: corsHeaders });
});
