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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validTranslationPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    sourceText: "Bonjour tout le monde",
    detectedLanguage: "French",
    languageCode: "FR",
    englishTranslation: "Hello everyone",
    pronunciationGuide: "",
    nuanceNote: "Standard friendly French greeting.",
    alternativePhrasing: "Hi everybody",
    tone: "Natural",
    imageTranslation: false,
    saved: false,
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

test("Unauthenticated user cannot read, list, create, update, or delete translations", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const docRef = unauthDb.collection("users").doc(ALICE_UID).collection("translations").doc("tr_1");

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("translations").get());
  await assertFails(docRef.get());
  await assertFails(docRef.set(validTranslationPayload(ALICE_UID)));
  await assertFails(docRef.update({ saved: true, updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(docRef.delete());
});

test("Authenticated owner can create, read, list, toggle saved, and delete own translations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const colRef = aliceDb.collection("users").doc(ALICE_UID).collection("translations");
  const docRef = colRef.doc("tr_1");

  // Create
  await assertSucceeds(docRef.set(validTranslationPayload(ALICE_UID)));

  // Get and ordered list query matching Kotlin TranslationRepository
  await assertSucceeds(docRef.get());
  await assertSucceeds(colRef.orderBy("createdAt", "desc").get());
  await assertSucceeds(colRef.where("saved", "==", false).get());

  // Partial update toggling bookmark
  await assertSucceeds(
    docRef.update({
      saved: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Delete
  await assertSucceeds(docRef.delete());
});

test("Authenticated user cannot read, write, or delete another user's translations", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("translations")
      .doc("bob_tr_1")
      .set(validTranslationPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobCol = aliceDb.collection("users").doc(BOB_UID).collection("translations");
  const bobDoc = bobCol.doc("bob_tr_1");

  await assertFails(bobCol.get());
  await assertFails(bobDoc.get());
  await assertFails(bobCol.doc("alice_injected").set(validTranslationPayload(ALICE_UID)));
  await assertFails(bobDoc.update({ saved: true, updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(bobDoc.delete());
});

test("Rejects @DocumentId id field, ghost fields, invalid tone, future timestamp, and immutable edits", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const colRef = aliceDb.collection("users").doc(ALICE_UID).collection("translations");

  // Rejects @DocumentId `id` field in payload
  await assertFails(
    colRef.doc("tr_bad_id").set(validTranslationPayload(ALICE_UID, { id: "tr_bad_id" }))
  );

  // Rejects shadow/ghost field
  await assertFails(
    colRef.doc("tr_ghost").set(validTranslationPayload(ALICE_UID, { isAdmin: true }))
  );

  // Rejects invalid tone enum
  await assertFails(
    colRef.doc("tr_tone").set(validTranslationPayload(ALICE_UID, { tone: "Sarcastic" }))
  );

  // Rejects mismatched userId
  await assertFails(
    colRef.doc("tr_spoof").set(validTranslationPayload(BOB_UID))
  );

  // Rejects future timestamp
  await assertFails(
    colRef.doc("tr_future").set(
      validTranslationPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) })
    )
  );

  // Rejects immutable field changes on update
  await assertSucceeds(colRef.doc("tr_immutable").set(validTranslationPayload(ALICE_UID)));
  await assertFails(
    colRef.doc("tr_immutable").update({
      englishTranslation: "Tampered text",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    colRef.doc("tr_immutable").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
