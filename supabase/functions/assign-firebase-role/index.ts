// Spark-compatible custom-claim assigner (Supabase Edge Function — Free Tier).
//
// Why this exists:
//   Firebase Cloud Functions (blocking `beforeUserCreated` and `onCreate`) require
//   the paid Blaze plan. This Edge Function runs inside your existing Supabase
//   project (`jrshskcdfajokdhhubap`) on the free tier — zero Blaze upgrade needed.
//
// Required Supabase Secret (never embed in Android or commit to git):
//   supabase secrets set FIREBASE_SERVICE_ACCOUNT_JSON="$(cat path/to/sa.json)"
//   (Grant the service account ONLY `roles/firebaseauth.admin` — Firebase Authentication Admin.)
//
// Deploy (ONLY after your explicit approval):
//   supabase functions deploy assign-firebase-role --no-verify-jwt --project-ref jrshskcdfajokdhhubap
//
// Flow:
//   1. Client signs in with Firebase Auth and sends `Authorization: Bearer <firebase-id-token>`.
//   2. This function cryptographically verifies the RS256 Firebase JWT against Google's
//      public JWKS, enforcing `iss`, `aud == "dande-music"`, `exp`, and non-empty `sub`.
//   3. Using a short-lived Google OAuth2 access token minted from the service account,
//      it fetches existing `customAttributes`, verifies the user exists and is not disabled,
//      preserves unrelated claims, merges `{ role: "authenticated" }`, and updates the user
//      via Firebase Identity Toolkit REST API.
//   4. Client calls `user.getIdToken(true)` to obtain the refreshed token carrying
//      `role: "authenticated"`, then calls Supabase normally.

import { createRemoteJWKSet, jwtVerify, SignJWT, importPKCS8 } from "npm:jose@5.9.6";

const FIREBASE_PROJECT_ID = "dande-music";
const EXPECTED_ISSUER = `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`;
const FIREBASE_JWKS = createRemoteJWKSet(
  new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"),
);

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

interface ServiceAccount {
  client_email: string;
  private_key: string;
  project_id: string;
}

class UpstreamAuthError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "UpstreamAuthError";
  }
}

class ConfigError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "ConfigError";
  }
}

function jsonResponse(body: Record<string, unknown>, status: number): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...CORS_HEADERS, "Content-Type": "application/json" },
  });
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function parseServiceAccount(raw: string | undefined): ServiceAccount {
  if (!raw || raw.trim().length === 0) {
    throw new ConfigError("Missing service account secret");
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new ConfigError("Invalid service account JSON");
  }
  if (!isPlainObject(parsed)) {
    throw new ConfigError("Service account secret must be a JSON object");
  }
  const projectId = typeof parsed.project_id === "string" ? parsed.project_id.trim() : "";
  const clientEmail = typeof parsed.client_email === "string" ? parsed.client_email.trim() : "";
  const privateKey = typeof parsed.private_key === "string" ? parsed.private_key.trim() : "";

  if (!projectId || !clientEmail || !privateKey) {
    throw new ConfigError("Service account missing required project_id, client_email, or private_key");
  }
  if (projectId !== FIREBASE_PROJECT_ID) {
    throw new ConfigError("Service account project_id mismatch");
  }
  return {
    project_id: projectId,
    client_email: clientEmail,
    private_key: privateKey,
  };
}

function parseCustomAttributes(raw: unknown): Record<string, unknown> {
  if (raw === undefined || raw === null || raw === "") {
    return {};
  }
  if (typeof raw !== "string") {
    throw new UpstreamAuthError("Unexpected customAttributes type");
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new UpstreamAuthError("Malformed customAttributes JSON");
  }
  if (!isPlainObject(parsed)) {
    throw new UpstreamAuthError("customAttributes must be a plain JSON object");
  }
  return parsed;
}

async function getGoogleAdminAccessToken(sa: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const key = await importPKCS8(sa.private_key, "RS256");
  const assertion = await new SignJWT({
    scope: "https://www.googleapis.com/auth/identitytoolkit",
  })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(sa.client_email)
    .setSubject(sa.client_email)
    .setAudience("https://oauth2.googleapis.com/token")
    .setIssuedAt(now)
    .setExpirationTime(now + 300)
    .sign(key);

  const resp = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!resp.ok) {
    throw new UpstreamAuthError(`OAuth token exchange failed (HTTP ${resp.status})`);
  }
  const data = await resp.json();
  const accessToken = isPlainObject(data) && typeof data.access_token === "string"
    ? data.access_token.trim()
    : "";
  if (!accessToken) {
    throw new UpstreamAuthError("OAuth token response missing access_token");
  }
  return accessToken;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405);
  }

  // 1. Extract Bearer token (request body and query params are strictly ignored).
  const authHeader = req.headers.get("Authorization") ?? "";
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
  if (!token) {
    return jsonResponse({ error: "Missing Bearer Firebase ID token" }, 401);
  }

  // 2. Cryptographically verify Firebase ID token signature, iss, aud, and exp.
  let uid: string;
  let tokenRole: unknown;
  try {
    const { payload } = await jwtVerify(token, FIREBASE_JWKS, {
      issuer: EXPECTED_ISSUER,
      audience: FIREBASE_PROJECT_ID,
      algorithms: ["RS256"],
    });
    uid = typeof payload.sub === "string" ? payload.sub.trim() : "";
    tokenRole = payload.role;
  } catch {
    return jsonResponse({ error: "Invalid or expired Firebase ID token" }, 401);
  }

  if (!uid) {
    return jsonResponse({ error: "Invalid Firebase subject claim" }, 401);
  }

  if (tokenRole === "authenticated") {
    return jsonResponse({ ok: true, uid, updated: false, role: "authenticated" }, 200);
  }

  // 3. Validate service-account config and update caller's own custom claims only.
  try {
    const sa = parseServiceAccount(Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON"));
    const adminToken = await getGoogleAdminAccessToken(sa);
    const baseApi = `https://identitytoolkit.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}`;

    // Read existing user record & claims so we never overwrite unrelated claims.
    const lookupResp = await fetch(`${baseApi}/accounts:lookup`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${adminToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ localId: [uid] }),
    });
    if (!lookupResp.ok) {
      throw new UpstreamAuthError(`accounts:lookup failed (HTTP ${lookupResp.status})`);
    }
    const lookupJson: unknown = await lookupResp.json();
    const users = isPlainObject(lookupJson) && Array.isArray(lookupJson.users)
      ? lookupJson.users
      : [];
    const userRecord = isPlainObject(users[0]) ? users[0] : null;
    if (!userRecord) {
      return jsonResponse({ error: "Firebase user not found" }, 401);
    }
    if (userRecord.disabled === true) {
      return jsonResponse({ error: "Firebase user account is disabled" }, 403);
    }

    const existingClaims = parseCustomAttributes(userRecord.customAttributes);
    if (existingClaims.role === "authenticated") {
      return jsonResponse({ ok: true, uid, updated: false, role: "authenticated" }, 200);
    }

    const mergedClaims = { ...existingClaims, role: "authenticated" };
    const updateResp = await fetch(`${baseApi}/accounts:update`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${adminToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        localId: uid,
        customAttributes: JSON.stringify(mergedClaims),
      }),
    });
    if (!updateResp.ok) {
      throw new UpstreamAuthError(`accounts:update failed (HTTP ${updateResp.status})`);
    }

    return jsonResponse({ ok: true, uid, updated: true, role: "authenticated" }, 200);
  } catch (err) {
    if (err instanceof ConfigError) {
      console.error("[assign-firebase-role] ConfigError:", err.message);
      return jsonResponse({ error: "Server configuration error" }, 500);
    }
    if (err instanceof UpstreamAuthError) {
      console.error("[assign-firebase-role] UpstreamAuthError:", err.message);
      return jsonResponse({ error: "Upstream authentication service error" }, 502);
    }
    console.error("[assign-firebase-role] Unexpected error:", err instanceof Error ? err.name : "unknown");
    return jsonResponse({ error: "Internal server error" }, 500);
  }
});
