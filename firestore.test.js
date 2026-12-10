const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validMealPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    mealName: "Chicken Adobo with Rice",
    calories: 510,
    proteinGrams: 36.0,
    carbsGrams: 48.0,
    fatsGrams: 20.0,
    fiberGrams: 1.5,
    sugarGrams: 3.0,
    mealType: "Lunch",
    timestamp: Date.now() - 5000,
    localImagePath: "",
    notes: "150g chicken, 1 cup steamed rice",
    aiEstimated: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validFavoritePayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    mealName: "Morning Protein Oats",
    calories: 380,
    proteinGrams: 28.0,
    carbsGrams: 46.0,
    fatsGrams: 8.0,
    fiberGrams: 6.0,
    sugarGrams: 9.0,
    mealType: "Breakfast",
    notes: "1 cup oats + 1 scoop whey",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validWaterPayload(uid, dateKey = "2026-12-06", overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    dateKey,
    amountMl: 1250,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validGoalsPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    targetCalories: 2200,
    targetProtein: 165.0,
    targetCarbs: 210.0,
    targetFats: 70.0,
    targetWaterMl: 2500,
    createdAt: now,
    updatedAt: now,
    ...overrides,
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

// --- Unauthenticated Denial ---
test("Unauthenticated users are denied across all collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).collection("meals").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("meals").doc("m1").set(validMealPayload(ALICE_UID))
  );
  await assertFails(db.collection("users").doc(ALICE_UID).collection("favorites").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("water").doc("2026-12-06").set(validWaterPayload(ALICE_UID))
  );
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("settings").doc("goals").get()
  );
});

// --- Meals CRUD, Queries & Security Bounds ---
test("Owner can create, list, query by timestamp range, partially update, and delete meals", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const mealRef = aliceDb.collection("users").doc(ALICE_UID).collection("meals").doc("meal_1");

  await assertSucceeds(mealRef.set(validMealPayload(ALICE_UID)));

  // Mirror Kotlin repository range query
  const now = Date.now();
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meals")
      .where("timestamp", ">=", now - 86400000)
      .where("timestamp", "<=", now + 86400000)
      .orderBy("timestamp", "desc")
      .get()
  );

  // Mirror Kotlin partial update (preserves createdAt, userId, aiEstimated)
  await assertSucceeds(
    mealRef.update({
      mealName: "Chicken Adobo (Extra Chicken)",
      calories: 590,
      proteinGrams: 46.0,
      carbsGrams: 48.0,
      fatsGrams: 22.0,
      fiberGrams: 1.5,
      sugarGrams: 3.0,
      mealType: "Dinner",
      notes: "200g chicken",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    mealRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / @DocumentId 'id' field on create
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meals")
      .doc("meal_2")
      .set(validMealPayload(ALICE_UID, { id: "meal_2" }))
  );

  // Reject future timestamp spoofing
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meals")
      .doc("meal_future")
      .set(validMealPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Reject negative calories or invalid mealType
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meals")
      .doc("meal_bad")
      .set(validMealPayload(ALICE_UID, { calories: -50 }))
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("meals")
      .doc("meal_bad_type")
      .set(validMealPayload(ALICE_UID, { mealType: "MidnightFeast" }))
  );

  await assertSucceeds(mealRef.delete());
});

// --- Cross-User Isolation ---
test("Another authenticated user cannot read, write, update, or delete Alice's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).collection("meals").doc("m1").set(validMealPayload(ALICE_UID));
    await db.collection("users").doc(ALICE_UID).collection("favorites").doc("f1").set(validFavoritePayload(ALICE_UID));
    await db.collection("users").doc(ALICE_UID).collection("water").doc("2026-12-06").set(validWaterPayload(ALICE_UID));
    await db.collection("users").doc(ALICE_UID).collection("settings").doc("goals").set(validGoalsPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("meals").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("meals").doc("m1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("meals").doc("m1").delete());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("meals").doc("m2").set(validMealPayload(ALICE_UID))
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("favorites").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("water").doc("2026-12-06").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("settings").doc("goals").get());
});

// --- Favorites CRUD ---
test("Owner can create, list, and delete favorite meals", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const favRef = aliceDb.collection("users").doc(ALICE_UID).collection("favorites").doc("fav_1");

  await assertSucceeds(favRef.set(validFavoritePayload(ALICE_UID)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("favorites").orderBy("createdAt", "desc").get()
  );
  await assertSucceeds(favRef.delete());
});

// --- Water Logs CRUD & Bounds ---
test("Owner can create and update daily water logs with dateKey and bounds validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const waterRef = aliceDb.collection("users").doc(ALICE_UID).collection("water").doc("2026-12-06");

  await assertSucceeds(waterRef.set(validWaterPayload(ALICE_UID, "2026-12-06")));
  await assertSucceeds(
    waterRef.update({
      amountMl: 1750,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mismatched dateKey vs doc ID
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("water")
      .doc("2026-12-07")
      .set(validWaterPayload(ALICE_UID, "2026-12-06"))
  );

  // Reject out-of-bounds water
  await assertFails(
    waterRef.update({
      amountMl: 50000,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

// --- Macro & Hydration Goals ---
test("Owner can create and update macro and water goals only at settings/goals", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const goalsRef = aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("goals");

  await assertSucceeds(goalsRef.set(validGoalsPayload(ALICE_UID)));
  await assertSucceeds(
    goalsRef.update({
      targetCalories: 2400,
      targetProtein: 180.0,
      targetCarbs: 230.0,
      targetFats: 75.0,
      targetWaterMl: 3000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject arbitrary setting doc ID
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("hacked").set(validGoalsPayload(ALICE_UID))
  );
});
