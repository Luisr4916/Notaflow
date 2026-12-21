const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_pianist_123";
const BOB_UID = "bob_pianist_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    displayName: "Alice",
    noiseGateRms: 0.025,
    stabilityFrames: 3,
    touchSynthEnabled: true,
    microphoneEnabled: true,
    totalXp: 0,
    bestStreak: 0,
    createdAt: now,
    updatedAt: now,
  };
}

function validLessonProgressPayload(uid, lessonId, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    lessonId,
    bestAccuracy: 95,
    stars: 3,
    completions: 1,
    bestStreak: 9,
    createdAt: now,
    lastPlayedAt: now,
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

test("Unauthenticated user cannot read or write user profiles or lesson progress", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID)));
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("lessonProgress").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("lessonProgress")
      .doc("lesson_middle_c")
      .set(validLessonProgressPayload(ALICE_UID, "lesson_middle_c"))
  );
});

test("Authenticated owner: valid Kotlin profile create & calibration/XP updates succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, created))
  );

  // Action 1: Calibration update (mirrors CloudProgressRepository.saveCalibrationSettings)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      noiseGateRms: 0.04,
      stabilityFrames: 2,
      touchSynthEnabled: false,
      microphoneEnabled: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action 2: XP/streak update (mirrors CloudProgressRepository.recordLessonCompletion)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice",
      totalXp: 120,
      bestStreak: 15,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / shadow update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      noiseGateRms: 0.03,
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      noiseGateRms: 0.03,
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject out-of-range noiseGateRms (Value Poisoning)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      noiseGateRms: 99.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject @DocumentId 'id' field on create
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...validProfilePayload(ALICE_UID, created),
      id: ALICE_UID,
    })
  );

  // Reject future tampered timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      noiseGateRms: 0.03,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Authenticated owner: valid Kotlin lessonProgress create, update, and list query succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const progressCol = aliceDb.collection("users").doc(ALICE_UID).collection("lessonProgress");

  // Empty subcollection list query must succeed (mirrors observeLessonProgress)
  await assertSucceeds(progressCol.get());

  // Create lesson progress (mirrors recordLessonCompletion)
  await assertSucceeds(
    progressCol.doc("lesson_ode_to_joy").set(
      validLessonProgressPayload(ALICE_UID, "lesson_ode_to_joy", created)
    )
  );

  // Partial update on subsequent completion
  await assertSucceeds(
    progressCol.doc("lesson_ode_to_joy").update({
      bestAccuracy: 98,
      stars: 3,
      completions: 2,
      bestStreak: 24,
      lastPlayedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject stars > 3
  await assertFails(
    progressCol.doc("lesson_ode_to_joy").update({
      stars: 5,
      lastPlayedAt: new Date(Date.now() - 500),
    })
  );

  // Reject mutating immutable lessonId
  await assertFails(
    progressCol.doc("lesson_ode_to_joy").update({
      lessonId: "lesson_middle_c",
      lastPlayedAt: new Date(Date.now() - 500),
    })
  );

  // List populated subcollection succeeds
  await assertSucceeds(progressCol.get());
});

test("Cross-user isolation: Alice cannot read or modify Bob's profile or lesson progress", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db.collection("users").doc(BOB_UID).set(validProfilePayload(BOB_UID));
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("lessonProgress")
      .doc("lesson_middle_c")
      .set(validLessonProgressPayload(BOB_UID, "lesson_middle_c"));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).update({
      totalXp: 9999,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("lessonProgress").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("lessonProgress")
      .doc("lesson_middle_c")
      .get()
  );
});
