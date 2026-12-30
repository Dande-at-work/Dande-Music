"use strict";

/**
 * Shared pure helpers for assigning Supabase's required `role: "authenticated"`
 * custom claim on Firebase Auth tokens while preserving all existing claims.
 */
const TARGET_ROLE_CLAIM = "authenticated";
const TARGET_PROJECT_ID = "dande-music";

function mergeAuthenticatedRoleClaim(existingClaims) {
  const base =
    existingClaims && typeof existingClaims === "object" && !Array.isArray(existingClaims)
      ? existingClaims
      : {};
  const alreadySet = base.role === TARGET_ROLE_CLAIM;
  return {
    changed: !alreadySet,
    claims: alreadySet ? { ...base } : { ...base, role: TARGET_ROLE_CLAIM },
  };
}

module.exports = {
  TARGET_ROLE_CLAIM,
  TARGET_PROJECT_ID,
  mergeAuthenticatedRoleClaim,
};
