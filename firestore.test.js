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

test("Unauthenticated user cannot read or write documents or pages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/documents`).get());
  await assertFails(
    unauthDb.doc(`users/${ALICE_UID}/documents/doc_1`).set({
      userId: ALICE_UID,
      title: "Sample",
      originalFileName: "sample.pdf",
      totalPages: 2,
      completedPages: 0,
      failedPages: 0,
      status: "PENDING",
      modelUsed: "gemini-4-hydrogen",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/documents/doc_1/pages`).get());
});

test("Owner can create, list, partially update, and delete OCR document", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_1`).set({
      userId: ALICE_UID,
      title: "اردو کتاب",
      originalFileName: "urdu_book.pdf",
      totalPages: 10,
      completedPages: 0,
      failedPages: 0,
      status: "PENDING",
      modelUsed: "gemini-4-hydrogen",
      createdAt: created,
      updatedAt: created,
    })
  );

  // List matches repository query
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/documents`).get());

  // Partial update preserves immutable fields
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_1`).update({
      completedPages: 3,
      failedPages: 0,
      status: "PROCESSING",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field on create
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_2`).set({
      id: "doc_2",
      userId: ALICE_UID,
      title: "Ghost ID",
      originalFileName: "ghost.pdf",
      totalPages: 1,
      completedPages: 0,
      failedPages: 0,
      status: "PENDING",
      modelUsed: "gemini-4-hydrogen",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_1`).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_3`).set({
      userId: ALICE_UID,
      title: "Future",
      originalFileName: "future.pdf",
      totalPages: 1,
      completedPages: 0,
      failedPages: 0,
      status: "PENDING",
      modelUsed: "gemini-4-hydrogen",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/documents/doc_1`).delete());
});

test("Owner can create, update, and list RTL pages; cross-user access is denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_1/pages/page_1`).set({
      userId: ALICE_UID,
      pageNumber: 1,
      extractedText: "بسم اللہ الرحمن الرحیم",
      status: "COMPLETED",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_1/pages/page_1`).update({
      extractedText: "بسم اللہ الرحمن الرحیم — ترمیم شدہ",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Optional errorMessage allowed when FAILED
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_1/pages/page_2`).set({
      userId: ALICE_UID,
      pageNumber: 2,
      extractedText: "",
      status: "FAILED",
      errorMessage: "HTTP 503",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user isolation
  await assertFails(bobDb.doc(`users/${ALICE_UID}/documents/doc_1/pages/page_1`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/documents/doc_1/pages`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/documents/doc_1/pages/page_1`).update({
      extractedText: "Tampered",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  // Reject invalid status enum
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/documents/doc_1/pages/page_3`).set({
      userId: ALICE_UID,
      pageNumber: 3,
      extractedText: "",
      status: "INVALID_STATE",
      createdAt: created,
      updatedAt: created,
    })
  );
});
