"use strict";

const admin = require("firebase-admin");
const { beforeUserCreated, beforeUserSignedIn } = require("firebase-functions/v2/identity");
const functionsV1 = require("firebase-functions/v1");
const { mergeAuthenticatedRoleClaim, TARGET_PROJECT_ID } = require("./claims_helper");

if (!admin.apps.length) {
  admin.initializeApp({ projectId: TARGET_PROJECT_ID });
}

/**
 * PREFERRED (Requires Firebase Authentication with Identity Platform):
 * Synchronous blocking functions inject `role: "authenticated"` into the initial
 * ID token immediately at sign-up and keep it present on every sign-in while
 * preserving all existing custom claims.
 */
exports.assignRoleBeforeUserCreated = beforeUserCreated((event) => {
  const existing = event?.data?.customClaims || {};
  const { claims } = mergeAuthenticatedRoleClaim(existing);
  return { customClaims: claims };
});

exports.ensureRoleBeforeUserSignedIn = beforeUserSignedIn((event) => {
  const existing = event?.data?.customClaims || {};
  const { changed, claims } = mergeAuthenticatedRoleClaim(existing);
  if (!changed) {
    return {};
  }
  return { customClaims: claims };
});

/**
 * FALLBACK (For standard Firebase Auth WITHOUT Identity Platform):
 * Asynchronous `onCreate` trigger assigns `role: "authenticated"` after account creation.
 *
 * IMPORTANT: Because `onCreate` runs asynchronously, the user's VERY FIRST ID token may
 * NOT yet contain `role: "authenticated"`. The Dande Music Android client handles this
 * by calling `getIdToken(forceRefresh = true)` in `SocialRepository.syncFirebaseSessionWithSupabase()`.
 */
exports.assignRoleOnUserCreateFallback = functionsV1.auth.user().onCreate(async (user) => {
  const existing = user.customClaims || {};
  const { changed, claims } = mergeAuthenticatedRoleClaim(existing);
  if (!changed) {
    return;
  }
  await admin.auth().setCustomUserClaims(user.uid, claims);
});
