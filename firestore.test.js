const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validTimestamp() {
  return new Date(Date.now() - 1000);
}

function makeValidUserProfile(uid, ts) {
  return {
    userId: uid,
    displayName: "Alice Mindful",
    handle: "@alice",
    email: "alice@example.com",
    dailyReelQuota: 150,
    dailyMinuteQuota: 120,
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeValidDailyStat(uid, dateKey, ts) {
  return {
    userId: uid,
    dateKey,
    dayEpochMillis: 1761264000000,
    instagramForegroundSeconds: 1800,
    estimatedReelSeconds: 1296,
    reelsDetected: 24,
    reelsEstimated: 20,
    accuracyTier: "SIGNAL_ASSISTED",
    sessionsCount: 3,
    longestSessionSeconds: 720,
    peakHour: 21,
    clientUpdatedAtMillis: 1761300000000,
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeValidSession(uid, dateKey, ts) {
  return {
    userId: uid,
    dateKey,
    startTimeMillis: 1761300000000,
    endTimeMillis: 1761300600000,
    instagramForegroundSeconds: 600,
    estimatedReelSeconds: 432,
    reelsDetected: 11,
    reelsEstimated: 0,
    accuracyTier: "SIGNAL_ASSISTED",
    source: "ACCESSIBILITY_SIGNAL",
    category: "Medium scroll",
    deleted: false,
    clientUpdatedAtMillis: 1761300600000,
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeValidSettings(uid, ts) {
  return {
    userId: uid,
    dailyReelQuota: 150,
    dailyMinuteQuota: 120,
    thresholdLowMax: 30,
    thresholdModerateMax: 75,
    thresholdHighMax: 150,
    softFrictionEnabled: false,
    breathingDelaySeconds: 5.0,
    sleepGuardEnabled: true,
    sleepGuardStartHour: 22,
    sleepGuardEndHour: 7,
    reelIslandEnabled: true,
    islandAlignment: "CENTER",
    islandOpacity: 0.85,
    islandScale: "COMPACT",
    quotaAlertsEnabled: true,
    themeMode: "Obsidian Dark (System Default)",
    clientUpdatedAtMillis: 1761300600000,
    createdAt: ts,
    updatedAt: ts,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated callers are denied read/write across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = validTimestamp();

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(makeValidUserProfile(ALICE_UID, ts))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("daily_stats")
      .doc("2026-10-24")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("preferences")
      .get()
  );
});

test("Owner can create, read, and partially update own profile while preserving immutable fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = validTimestamp();
  const profileRef = aliceDb.collection("users").doc(ALICE_UID);

  await assertSucceeds(profileRef.set(makeValidUserProfile(ALICE_UID, ts)));
  await assertSucceeds(profileRef.get());

  // Listing /users must always fail to prevent PII enumeration
  await assertFails(aliceDb.collection("users").get());

  // Valid partial update
  await assertSucceeds(
    profileRef.update({
      displayName: "Alice Updated",
      dailyReelQuota: 120,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    profileRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject ghost field / @DocumentId 'id' leakage
  await assertFails(
    profileRef.update({
      id: ALICE_UID,
      isAdmin: true,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Cross-user access to another user's profile, daily_stats, sessions, and settings is denied", async () => {
  const ts = validTimestamp();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("users").doc(BOB_UID).set(makeValidUserProfile(BOB_UID, ts));
    await adminDb
      .collection("users")
      .doc(BOB_UID)
      .collection("daily_stats")
      .doc("2026-10-24")
      .set(makeValidDailyStat(BOB_UID, "2026-10-24", ts));
    await adminDb
      .collection("users")
      .doc(BOB_UID)
      .collection("sessions")
      .doc("sess_bob")
      .set(makeValidSession(BOB_UID, "2026-10-24", ts));
    await adminDb
      .collection("users")
      .doc(BOB_UID)
      .collection("settings")
      .doc("preferences")
      .set(makeValidSettings(BOB_UID, ts));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).update({ displayName: "Hijack", updatedAt: ts })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("daily_stats").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("sessions").doc("sess_bob").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("settings")
      .doc("preferences")
      .set(makeValidSettings(BOB_UID, ts))
  );
});

test("Owner can manage daily_stats, sessions, and settings subcollections with strict schema validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = validTimestamp();
  const userDoc = aliceDb.collection("users").doc(ALICE_UID);

  // Empty list queries on user-scoped subcollections must succeed
  await assertSucceeds(userDoc.collection("daily_stats").get());
  await assertSucceeds(userDoc.collection("sessions").get());
  await assertSucceeds(userDoc.collection("settings").get());

  // Valid daily_stat create & update
  const statRef = userDoc.collection("daily_stats").doc("2026-10-24");
  await assertSucceeds(statRef.set(makeValidDailyStat(ALICE_UID, "2026-10-24", ts)));
  await assertSucceeds(
    statRef.update({
      reelsDetected: 30,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Invalid dateKey or future timestamp must fail
  await assertFails(
    userDoc
      .collection("daily_stats")
      .doc("bad-date")
      .set(makeValidDailyStat(ALICE_UID, "bad-date", ts))
  );
  await assertFails(
    userDoc
      .collection("daily_stats")
      .doc("2026-10-25")
      .set(makeValidDailyStat(ALICE_UID, "2026-10-25", new Date(Date.now() + 60000)))
  );

  // Valid session create & soft delete
  const sessRef = userDoc.collection("sessions").doc("sess_alice_1");
  await assertSucceeds(sessRef.set(makeValidSession(ALICE_UID, "2026-10-24", ts)));
  await assertSucceeds(
    sessRef.update({
      deleted: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Valid settings create & threshold ordering check
  const settingsRef = userDoc.collection("settings").doc("preferences");
  await assertSucceeds(settingsRef.set(makeValidSettings(ALICE_UID, ts)));
  await assertFails(
    settingsRef.update({
      thresholdLowMax: 100,
      thresholdModerateMax: 50,
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Device-scoped backup paths enforce owner isolation, schema v2, and multi-device separation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = validTimestamp();

  const devA = "dev_alpha-1111";
  const devB = "dev_beta-2222";
  const dateKey = "2026-12-01";

  const makeDeviceDaily = (uid, deviceId, fgSecs) => ({
    userId: uid,
    deviceId,
    dateKey,
    dayEpochMillis: 1764547200000,
    instagramForegroundSeconds: fgSecs,
    estimatedReelSeconds: Math.floor(fgSecs * 0.65),
    reelsDetected: 0,
    reelsEstimated: 18,
    accuracyTier: "USAGE_ESTIMATE",
    sessionsCount: 2,
    longestSessionSeconds: 600,
    peakHour: 21,
    clientUpdatedAtMillis: 1764580000000,
    schemaVersion: 2,
    updatedAt: ts,
  });

  const makeDeviceSession = (uid, deviceId, sessionId) => ({
    userId: uid,
    deviceId,
    sessionId,
    dateKey,
    startTimeMillis: 1764570000000,
    endTimeMillis: 1764570600000,
    instagramForegroundSeconds: 600,
    estimatedReelSeconds: 390,
    reelsDetected: 0,
    reelsEstimated: 12,
    accuracyTier: "USAGE_ESTIMATE",
    source: "USAGE_EVENTS",
    category: "Medium scroll",
    deleted: false,
    clientUpdatedAtMillis: 1764570600000,
    schemaVersion: 2,
    updatedAt: ts,
  });

  const aliceDevADaily = aliceDb
    .collection("users").doc(ALICE_UID)
    .collection("devices").doc(devA)
    .collection("daily_stats").doc(dateKey);

  const aliceDevBDaily = aliceDb
    .collection("users").doc(ALICE_UID)
    .collection("devices").doc(devB)
    .collection("daily_stats").doc(dateKey);

  // Device A and Device B write to separate documents using SetOptions.merge() semantics
  await assertSucceeds(aliceDevADaily.set(makeDeviceDaily(ALICE_UID, devA, 1200), { merge: true }));
  await assertSucceeds(aliceDevBDaily.set(makeDeviceDaily(ALICE_UID, devB, 2400), { merge: true }));

  // Idempotent merge re-upload on Device A succeeds without mutating Device B
  await assertSucceeds(
    aliceDevADaily.set(makeDeviceDaily(ALICE_UID, devA, 1500), { merge: true })
  );

  // Device A session create & merge re-upload
  const aliceDevASession = aliceDb
    .collection("users").doc(ALICE_UID)
    .collection("devices").doc(devA)
    .collection("sessions").doc("ue_2026-12-01_1764570000000");
  await assertSucceeds(
    aliceDevASession.set(makeDeviceSession(ALICE_UID, devA, "ue_2026-12-01_1764570000000"), { merge: true })
  );
  await assertSucceeds(
    aliceDevASession.set(makeDeviceSession(ALICE_UID, devA, "ue_2026-12-01_1764570000000"), { merge: true })
  );

  // Device ID mismatch in payload vs path must fail
  await assertFails(aliceDevADaily.set(makeDeviceDaily(ALICE_UID, devB, 1200), { merge: true }));

  // Cross-user and unauthenticated access to Alice's device-scoped backups must fail
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc(devA).collection("daily_stats").doc(dateKey).get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc(devA).collection("daily_stats").doc(dateKey).set(makeDeviceDaily(ALICE_UID, devA, 999))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").doc(devA).collection("sessions").doc("ue_2026-12-01_1764570000000").get()
  );
});

