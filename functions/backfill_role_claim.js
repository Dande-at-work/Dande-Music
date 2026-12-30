"use strict";

/**
 * Safe Firebase Auth custom-claim backfill script for Dande Music.
 *
 * Requirements:
 *   - Uses Application Default Credentials (GOOGLE_APPLICATION_CREDENTIALS or gcloud ADC).
 *   - Targets ONLY Firebase project `dande-music` (191292565721).
 *   - Never prints private credentials, service-account contents, or tokens.
 *
 * Usage:
 *   node backfill_role_claim.js --dry-run
 *   node backfill_role_claim.js
 */
const {
  TARGET_PROJECT_ID,
  TARGET_ROLE_CLAIM,
  mergeAuthenticatedRoleClaim,
} = require("./claims_helper");

async function runBackfill({ auth, dryRun = false, pageSize = 1000, logger = console }) {
  const summary = {
    projectId: TARGET_PROJECT_ID,
    dryRun,
    scanned: 0,
    updated: 0,
    skipped: 0,
    failed: 0,
    errors: [],
  };

  let pageToken = undefined;
  do {
    const page = await auth.listUsers(pageSize, pageToken);
    for (const user of page.users) {
      summary.scanned += 1;
      const { changed, claims } = mergeAuthenticatedRoleClaim(user.customClaims);
      if (!changed) {
        summary.skipped += 1;
        continue;
      }
      if (dryRun) {
        summary.updated += 1;
        logger.log(`[dry-run] Would assign role="${TARGET_ROLE_CLAIM}" to uid=${user.uid}`);
        continue;
      }
      try {
        await auth.setCustomUserClaims(user.uid, claims);
        summary.updated += 1;
      } catch (err) {
        summary.failed += 1;
        const msg = err && err.message ? err.message : String(err);
        summary.errors.push({ uid: user.uid, message: msg });
        logger.error(`[error] Failed uid=${user.uid}: ${msg}`);
      }
    }
    pageToken = page.pageToken;
  } while (pageToken);

  return summary;
}

async function main() {
  const dryRun = process.argv.includes("--dry-run");
  const envProject = process.env.GOOGLE_CLOUD_PROJECT || process.env.GCLOUD_PROJECT;
  if (envProject && envProject !== TARGET_PROJECT_ID) {
    console.error(
      `Refusing to run: environment project "${envProject}" does not match required "${TARGET_PROJECT_ID}".`,
    );
    process.exit(1);
  }

  const admin = require("firebase-admin");
  admin.initializeApp({
    credential: admin.credential.applicationDefault(),
    projectId: TARGET_PROJECT_ID,
  });

  console.log(
    `Starting Firebase Auth custom-claim backfill for project=${TARGET_PROJECT_ID} (dryRun=${dryRun})...`,
  );
  const summary = await runBackfill({ auth: admin.auth(), dryRun });
  console.log("Backfill summary:", JSON.stringify(summary, null, 2));

  if (summary.failed > 0) {
    process.exitCode = 1;
  }
}

if (require.main === module) {
  main().catch((err) => {
    console.error("Backfill aborted:", err && err.message ? err.message : String(err));
    process.exit(1);
  });
}

module.exports = { runBackfill };
