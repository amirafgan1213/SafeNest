const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "parent_alice_123";
const BOB_UID = "stranger_bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

function validPolicyPayload(uid, ts) {
  return {
    userId: uid,
    deviceRole: "PARENT",
    childName: "Alex's Phone",
    devicePaused: false,
    pinHash: "a1b2c3d4e5f60718293a4b5c6d7e8f90",
    biometricEnabled: true,
    dnsFilterEnabled: true,
    blockAdultDomains: true,
    blockGamblingDomains: true,
    customBlockedDomains: ["tiktok.com", "omegle.com"],
    flaggedKeywords: ["bully", "vape"],
    batteryLevel: 82,
    batteryOptimizationIgnored: true,
    networkStatus: "ONLINE",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validAppRulePayload(uid, ts) {
  return {
    userId: uid,
    packageName: "com.instagram.android",
    appName: "Instagram",
    blocked: false,
    dailyLimitMinutes: 45,
    status: "INSTALLED",
    todayUsageMinutes: 22,
    todayDataBytes: 52428800,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validSafeZonePayload(uid, ts) {
  return {
    userId: uid,
    name: "Lincoln Elementary",
    latitude: 37.7749,
    longitude: -122.4194,
    radiusMeters: 200.0,
    active: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validAlertPayload(uid, ts) {
  return {
    userId: uid,
    category: "KEYWORD_FLAG",
    severity: "HIGH",
    title: "Flagged chat keyword detected",
    detail: "Matched keyword 'bully' in incoming message",
    sourceApp: "WhatsApp",
    acknowledged: false,
    eventEpochMs: Date.now() - 5000,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validLocationPayload(uid, ts) {
  return {
    userId: uid,
    latitude: 37.7749,
    longitude: -122.4194,
    accuracyMeters: 12.5,
    zoneName: "Home",
    recordedEpochMs: Date.now() - 5000,
    createdAt: ts,
  };
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("config").doc("control_policy").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("config")
      .doc("control_policy")
      .set(validPolicyPayload(ALICE_UID, ts))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("alerts").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("app_rules").get()
  );
});

test("FamilyPolicy: owner create, parent update, heartbeat update, and security guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const ref = aliceDb.collection("users").doc(ALICE_UID).collection("config").doc("control_policy");

  // Create succeeds with exact Kotlin payload
  await assertSucceeds(ref.set(validPolicyPayload(ALICE_UID, created)));
  await assertSucceeds(ref.get());

  // Action 1: Parent pauses device
  await assertSucceeds(
    ref.update({
      devicePaused: true,
      updatedAt: updated,
    })
  );

  // Action 2: Child device health heartbeat
  await assertSucceeds(
    ref.update({
      batteryLevel: 14,
      batteryOptimizationIgnored: false,
      networkStatus: "OFFLINE",
      updatedAt: updated,
    })
  );

  // Reject cross-user access
  const bobRef = bobDb.collection("users").doc(ALICE_UID).collection("config").doc("control_policy");
  await assertFails(bobRef.get());
  await assertFails(bobRef.update({ devicePaused: false, updatedAt: updated }));

  // Reject shadow field injection
  await assertFails(ref.update({ isAdmin: true, updatedAt: updated }));

  // Reject immutable createdAt mutation
  await assertFails(ref.update({ createdAt: updated, updatedAt: updated }));

  // Reject future timestamp tampering
  await assertFails(
    ref.update({ devicePaused: false, updatedAt: new Date(Date.now() + 120000) })
  );

  // Reject @DocumentId 'id' field in create payload
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("config")
      .doc("extra_policy")
      .set({ id: "extra_policy", ...validPolicyPayload(ALICE_UID, created) })
  );
});

test("RemoteAppRule: create, parent toggle, child usage sync, and query alignment", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const ref = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("app_rules")
    .doc("com_instagram_android");

  await assertSucceeds(ref.set(validAppRulePayload(ALICE_UID, created)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("app_rules").get());

  // Parent toggles block & limit
  await assertSucceeds(
    ref.update({ blocked: true, dailyLimitMinutes: 30, updatedAt: updated })
  );

  // Child syncs usage & uninstall status
  await assertSucceeds(
    ref.update({
      appName: "Instagram",
      status: "UNINSTALLED",
      todayUsageMinutes: 34,
      todayDataBytes: 60000000,
      updatedAt: updated,
    })
  );

  // Reject mutating packageName
  await assertFails(
    ref.update({ packageName: "com.other.app", updatedAt: updated })
  );

  // Reject cross-user list
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("app_rules").get());
});

test("SafeZones, Alerts, and Locations: owner CRUD & immutability rules", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  // Safe Zone CRUD
  const zoneRef = aliceDb.collection("users").doc(ALICE_UID).collection("safe_zones").doc("zone_school");
  await assertSucceeds(zoneRef.set(validSafeZonePayload(ALICE_UID, created)));
  await assertSucceeds(zoneRef.update({ radiusMeters: 300.0, updatedAt: updated }));
  await assertFails(zoneRef.update({ radiusMeters: 99999.0, updatedAt: updated }));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("safe_zones").get());
  await assertSucceeds(zoneRef.delete());

  // Alerts CRUD + Kotlin ordered query
  const alertRef = aliceDb.collection("users").doc(ALICE_UID).collection("alerts").doc("alert_1");
  await assertSucceeds(alertRef.set(validAlertPayload(ALICE_UID, created)));
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("alerts")
      .orderBy("eventEpochMs", "desc")
      .limit(100)
      .get()
  );
  await assertSucceeds(alertRef.update({ acknowledged: true, updatedAt: updated }));
  // Reject tampering alert title
  await assertFails(alertRef.update({ title: "Tampered", updatedAt: updated }));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("alerts").get());

  // Locations: append-only (update denied)
  const locRef = aliceDb.collection("users").doc(ALICE_UID).collection("locations").doc("loc_1");
  await assertSucceeds(locRef.set(validLocationPayload(ALICE_UID, created)));
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("locations")
      .orderBy("recordedEpochMs", "desc")
      .limit(50)
      .get()
  );
  await assertFails(locRef.update({ zoneName: "Fake" }));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("locations").get());
});
