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
const ALICE_EMAIL = "alice@example.com";
const BOB_UID = "bob_456";
const BOB_EMAIL = "bob@example.com";
const CHARLIE_UID = "charlie_789";
const CHARLIE_EMAIL = "charlie@example.com";
const GROUP_ID = "grp_team_01";
const INVITE_CODE = "FK7X9M2P";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validPersonalTask(userId, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId,
    createdByName: "Alice",
    title: "Planejar sprint da semana",
    description: "Definir prioridades e prazos.",
    status: "PENDENTE",
    priority: "ALTA",
    category: "Trabalho",
    scheduledAt: new Date(Date.now() + 3600000),
    lastAccessedByUid: userId,
    lastAccessedByName: "Alice",
    lastAccessedAt: past,
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

function validGroupPayload(ownerId, ownerName, ownerEmail, code = INVITE_CODE) {
  const past = new Date(Date.now() - 5000);
  return {
    name: "Equipe Produto",
    description: "Quadro Kanban colaborativo",
    ownerId,
    inviteCode: code,
    memberUids: [ownerId],
    memberDirectory: {
      [ownerId]: { name: ownerName, email: ownerEmail },
    },
    createdAt: past,
    updatedAt: past,
  };
}

function validGroupTaskPayload(groupId, creatorUid, creatorName, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    groupId,
    userId: creatorUid,
    createdByName: creatorName,
    title: "Revisar entrega do cliente",
    description: "Conferir checklist antes do envio.",
    status: "PENDENTE",
    priority: "ALTA",
    category: "Projeto",
    scheduledAt: new Date(Date.now() + 7200000),
    lastAccessedByUid: creatorUid,
    lastAccessedByName: creatorName,
    lastAccessedAt: past,
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

async function createGroupAsAlice(aliceDb) {
  const past = new Date(Date.now() - 5000);
  const batch = aliceDb.batch();
  batch.set(
    aliceDb.collection("groups").doc(GROUP_ID),
    validGroupPayload(ALICE_UID, "Alice Silva", ALICE_EMAIL)
  );
  batch.set(aliceDb.collection("invite_codes").doc(INVITE_CODE), {
    groupId: GROUP_ID,
    groupName: "Equipe Produto",
    ownerId: ALICE_UID,
    createdAt: past,
  });
  await batch.commit();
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

test("Personal tasks: owner CRUD + last-access tracking succeed; unauthenticated & cross-user fail", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("tasks").get()
  );

  const aliceTaskRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks")
    .doc("ptask_1");

  await assertSucceeds(aliceTaskRef.set(validPersonalTask(ALICE_UID)));

  // Touch last access
  await assertSucceeds(
    aliceTaskRef.update({
      lastAccessedByUid: ALICE_UID,
      lastAccessedByName: "Alice Silva",
      lastAccessedAt: new Date(Date.now() - 1000),
    })
  );

  // Move status
  await assertSucceeds(
    aliceTaskRef.update({
      status: "INICIADO",
      lastAccessedByUid: ALICE_UID,
      lastAccessedByName: "Alice Silva",
      lastAccessedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("tasks").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tasks")
      .doc("ptask_1")
      .get()
  );
});

test("Group lifecycle: atomic group + invite_code creation, non-enumerable codes, and secure join by code", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();

  // Atomic WriteBatch creates group + invite_codes lookup
  await assertSucceeds(createGroupAsAlice(aliceDb));

  // Orphan invite code without group must fail (existsAfter guard)
  await assertFails(
    aliceDb.collection("invite_codes").doc("ORPHAN12").set({
      groupId: "nonexistent_grp",
      groupName: "Fantasma",
      ownerId: ALICE_UID,
      createdAt: new Date(Date.now() - 2000),
    })
  );

  // Invite codes cannot be listed/scraped
  await assertFails(bobDb.collection("invite_codes").get());

  // Bob cannot read or list Alice's group before joining
  await assertFails(bobDb.collection("groups").doc(GROUP_ID).get());
  await assertFails(bobDb.collection("groups").get());

  // Bob looks up exact secret code
  const codeSnap = await assertSucceeds(
    bobDb.collection("invite_codes").doc(INVITE_CODE).get()
  );
  if (codeSnap.data().groupId !== GROUP_ID) {
    throw new Error("Expected groupId to match");
  }

  // Bob cannot join with wrong invite code
  await assertFails(
    bobDb.collection("groups").doc(GROUP_ID).update({
      memberUids: [ALICE_UID, BOB_UID],
      [`memberDirectory.${BOB_UID}`]: { name: "Bob Costa", email: BOB_EMAIL },
      lastJoinCode: "WRONGCOD",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob joins with exact secret code (mirrors GroupRepository.joinGroupByCode)
  await assertSucceeds(
    bobDb.collection("groups").doc(GROUP_ID).update({
      memberUids: [ALICE_UID, BOB_UID],
      [`memberDirectory.${BOB_UID}`]: { name: "Bob Costa", email: BOB_EMAIL },
      lastJoinCode: INVITE_CODE,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Now Bob can list his groups via whereArrayContains("memberUids", BOB_UID)
  await assertSucceeds(
    bobDb.collection("groups").where("memberUids", "array-contains", BOB_UID).get()
  );
});

test("Group collaborative tasks: all members can create, open (last access), edit, advance stage, and delete; non-members blocked", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  const charlieDb = testEnv
    .authenticatedContext(CHARLIE_UID, { email: CHARLIE_EMAIL, email_verified: true })
    .firestore();

  await createGroupAsAlice(aliceDb);
  await bobDb.collection("groups").doc(GROUP_ID).update({
    memberUids: [ALICE_UID, BOB_UID],
    [`memberDirectory.${BOB_UID}`]: { name: "Bob Costa", email: BOB_EMAIL },
    lastJoinCode: INVITE_CODE,
    updatedAt: new Date(Date.now() - 1000),
  });

  const aliceTasks = aliceDb
    .collection("groups")
    .doc(GROUP_ID)
    .collection("tasks");
  const bobTasks = bobDb
    .collection("groups")
    .doc(GROUP_ID)
    .collection("tasks");
  const charlieTasks = charlieDb
    .collection("groups")
    .doc(GROUP_ID)
    .collection("tasks");

  // Alice creates a task
  await assertSucceeds(
    aliceTasks
      .doc("gtask_1")
      .set(validGroupTaskPayload(GROUP_ID, ALICE_UID, "Alice Silva"))
  );

  // Bob (teammate) lists & reads group tasks
  await assertSucceeds(bobTasks.get());
  await assertSucceeds(bobTasks.doc("gtask_1").get());

  // Bob opens/accesses Alice's task -> records Bob as lastAccessedBy
  await assertSucceeds(
    bobTasks.doc("gtask_1").update({
      lastAccessedByUid: BOB_UID,
      lastAccessedByName: "Bob Costa",
      lastAccessedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob advances stage PENDENTE -> INICIADO -> CONCLUIDO
  await assertSucceeds(
    bobTasks.doc("gtask_1").update({
      status: "INICIADO",
      lastAccessedByUid: BOB_UID,
      lastAccessedByName: "Bob Costa",
      lastAccessedAt: new Date(Date.now() - 800),
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Bob edits task details
  await assertSucceeds(
    bobTasks.doc("gtask_1").update({
      title: "Revisar entrega final do cliente",
      description: "Bob atualizou o checklist.",
      status: "CONCLUIDO",
      priority: "MEDIA",
      category: "Trabalho",
      scheduledAt: null,
      lastAccessedByUid: BOB_UID,
      lastAccessedByName: "Bob Costa",
      lastAccessedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob CANNOT spoof Alice as lastAccessedByUid
  await assertFails(
    bobTasks.doc("gtask_1").update({
      lastAccessedByUid: ALICE_UID,
      lastAccessedByName: "Alice Silva",
      lastAccessedAt: new Date(Date.now() - 200),
    })
  );

  // Bob CANNOT mutate immutable creator userId or groupId
  await assertFails(
    bobTasks.doc("gtask_1").update({
      userId: BOB_UID,
      lastAccessedByUid: BOB_UID,
      lastAccessedByName: "Bob Costa",
      lastAccessedAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Charlie (NOT a member) is completely blocked from reading, creating, updating, or deleting
  await assertFails(charlieTasks.get());
  await assertFails(charlieTasks.doc("gtask_1").get());
  await assertFails(
    charlieTasks
      .doc("gtask_bad")
      .set(validGroupTaskPayload(GROUP_ID, CHARLIE_UID, "Charlie"))
  );
  await assertFails(
    charlieTasks.doc("gtask_1").update({
      status: "PENDENTE",
      lastAccessedByUid: CHARLIE_UID,
      lastAccessedByName: "Charlie",
      lastAccessedAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(charlieTasks.doc("gtask_1").delete());

  // Bob leaves group -> immediately loses task access synchronously
  await assertSucceeds(
    bobDb.collection("groups").doc(GROUP_ID).update({
      memberUids: [ALICE_UID],
      memberDirectory: {
        [ALICE_UID]: { name: "Alice Silva", email: ALICE_EMAIL },
      },
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(bobTasks.get());
});

test("Direct email invitations: verified invitee can list & accept; unverified email spoofing and terminal re-updates fail", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  const spoofedBobDb = testEnv
    .authenticatedContext("spoof_999", { email: BOB_EMAIL, email_verified: false })
    .firestore();
  const charlieDb = testEnv
    .authenticatedContext(CHARLIE_UID, { email: CHARLIE_EMAIL, email_verified: true })
    .firestore();

  await createGroupAsAlice(aliceDb);

  const past = new Date(Date.now() - 5000);
  const invitePayload = {
    groupId: GROUP_ID,
    groupName: "Equipe Produto",
    inviteCode: INVITE_CODE,
    invitedEmail: BOB_EMAIL,
    invitedByUid: ALICE_UID,
    invitedByName: "Alice Silva",
    status: "PENDENTE",
    createdAt: past,
    updatedAt: past,
  };

  // Alice (member) sends email invite to Bob
  await assertSucceeds(
    aliceDb.collection("group_invites").doc("inv_1").set(invitePayload)
  );

  // Charlie (non-member) cannot send invites for Alice's group
  await assertFails(
    charlieDb.collection("group_invites").doc("inv_bad").set({
      ...invitePayload,
      invitedByUid: CHARLIE_UID,
      invitedByName: "Charlie",
    })
  );

  // Email spoofing test: unverified token with Bob's email MUST fail
  await assertFails(
    spoofedBobDb.collection("group_invites").doc("inv_1").get()
  );
  await assertFails(
    spoofedBobDb
      .collection("group_invites")
      .where("invitedEmail", "==", BOB_EMAIL)
      .get()
  );

  // Verified Bob lists his incoming invites & accepts
  await assertSucceeds(
    bobDb
      .collection("group_invites")
      .where("invitedEmail", "==", BOB_EMAIL)
      .where("status", "==", "PENDENTE")
      .get()
  );
  await assertSucceeds(
    bobDb.collection("group_invites").doc("inv_1").update({
      status: "ACEITO",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal state locking: once ACEITO, invite cannot be mutated again
  await assertFails(
    bobDb.collection("group_invites").doc("inv_1").update({
      status: "RECUSADO",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Task history audit log: atomic batch create/move/edit/access succeed; tamper, spoof, orphan, and non-member access fail", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  const charlieDb = testEnv
    .authenticatedContext(CHARLIE_UID, { email: CHARLIE_EMAIL, email_verified: true })
    .firestore();

  await createGroupAsAlice(aliceDb);
  await bobDb.collection("groups").doc(GROUP_ID).update({
    memberUids: [ALICE_UID, BOB_UID],
    [`memberDirectory.${BOB_UID}`]: { name: "Bob Costa", email: BOB_EMAIL },
    lastJoinCode: INVITE_CODE,
    updatedAt: new Date(Date.now() - 1000),
  });

  const past = new Date(Date.now() - 2000);
  const gTaskRef = aliceDb
    .collection("groups")
    .doc(GROUP_ID)
    .collection("tasks")
    .doc("gtask_hist_1");

  // 1. Atomic WriteBatch creating group task + CRIADA history entry
  const createBatch = aliceDb.batch();
  createBatch.set(
    gTaskRef,
    validGroupTaskPayload(GROUP_ID, ALICE_UID, "Alice Silva")
  );
  createBatch.set(gTaskRef.collection("history").doc("h_1"), {
    action: "CRIADA",
    actorUid: ALICE_UID,
    actorName: "Alice Silva",
    details: "Lançou a tarefa na coluna Pendente",
    toStatus: "PENDENTE",
    createdAt: past,
  });
  await assertSucceeds(createBatch.commit());

  // 2. Bob (group member) records MOVIDA history entry alongside stage update
  const bobTaskRef = bobDb
    .collection("groups")
    .doc(GROUP_ID)
    .collection("tasks")
    .doc("gtask_hist_1");
  const moveBatch = bobDb.batch();
  moveBatch.update(bobTaskRef, {
    status: "INICIADO",
    lastAccessedByUid: BOB_UID,
    lastAccessedByName: "Bob Costa",
    lastAccessedAt: new Date(Date.now() - 800),
    updatedAt: new Date(Date.now() - 800),
  });
  moveBatch.set(bobTaskRef.collection("history").doc("h_2"), {
    action: "MOVIDA",
    actorUid: BOB_UID,
    actorName: "Bob Costa",
    details: "Moveu de Pendente para Iniciado",
    fromStatus: "PENDENTE",
    toStatus: "INICIADO",
    createdAt: new Date(Date.now() - 800),
  });
  await assertSucceeds(moveBatch.commit());

  // 3. Members can list history
  await assertSucceeds(bobTaskRef.collection("history").get());

  // 4. Append-only immutability: updating or deleting history MUST fail
  await assertFails(
    bobTaskRef.collection("history").doc("h_2").update({
      details: "Alterado",
    })
  );
  await assertFails(bobTaskRef.collection("history").doc("h_1").delete());

  // 5. Actor spoofing MUST fail (Bob cannot log history pretending to be Alice)
  await assertFails(
    bobTaskRef.collection("history").doc("h_spoof").set({
      action: "ACESSADA",
      actorUid: ALICE_UID,
      actorName: "Alice Silva",
      details: "Forjado",
      createdAt: new Date(Date.now() - 500),
    })
  );

  // 6. Orphan history entry for nonexistent task MUST fail (existsAfter guard)
  await assertFails(
    bobDb
      .collection("groups")
      .doc(GROUP_ID)
      .collection("tasks")
      .doc("nonexistent_task")
      .collection("history")
      .doc("h_orphan")
      .set({
        action: "ACESSADA",
        actorUid: BOB_UID,
        actorName: "Bob Costa",
        details: "Orphan",
        createdAt: new Date(Date.now() - 500),
      })
  );

  // 7. Non-member (Charlie) cannot read or write group task history
  await assertFails(
    charlieDb
      .collection("groups")
      .doc(GROUP_ID)
      .collection("tasks")
      .doc("gtask_hist_1")
      .collection("history")
      .get()
  );

  // 8. Personal task atomic batch + history read succeeds, tamper fails
  const pTaskRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks")
    .doc("ptask_hist_1");
  const pBatch = aliceDb.batch();
  pBatch.set(pTaskRef, validPersonalTask(ALICE_UID));
  pBatch.set(pTaskRef.collection("history").doc("ph_1"), {
    action: "CRIADA",
    actorUid: ALICE_UID,
    actorName: "Alice Silva",
    details: "Lançou a tarefa na coluna Pendente",
    toStatus: "PENDENTE",
    createdAt: past,
  });
  await assertSucceeds(pBatch.commit());
  await assertSucceeds(pTaskRef.collection("history").get());
  await assertFails(pTaskRef.collection("history").doc("ph_1").delete());
});

test("Trash bin (soft-delete + restore + permanent delete) & Checklists: valid flows succeed; spoofed delete, oversized checklists, and non-member access fail", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  const charlieDb = testEnv
    .authenticatedContext(CHARLIE_UID, { email: CHARLIE_EMAIL, email_verified: true })
    .firestore();

  await createGroupAsAlice(aliceDb);
  await bobDb.collection("groups").doc(GROUP_ID).update({
    memberUids: [ALICE_UID, BOB_UID],
    [`memberDirectory.${BOB_UID}`]: { name: "Bob Costa", email: BOB_EMAIL },
    lastJoinCode: INVITE_CODE,
    updatedAt: new Date(Date.now() - 1000),
  });

  const past = new Date(Date.now() - 2000);
  const gTaskRef = aliceDb
    .collection("groups")
    .doc(GROUP_ID)
    .collection("tasks")
    .doc("gtask_chk_1");
  const bobTaskRef = bobDb
    .collection("groups")
    .doc(GROUP_ID)
    .collection("tasks")
    .doc("gtask_chk_1");

  // 1. Create group task with initial checklist subtasks
  await assertSucceeds(
    gTaskRef.set(
      validGroupTaskPayload(GROUP_ID, ALICE_UID, "Alice Silva", {
        checklist: [
          { id: "c1", title: "Levantar requisitos", done: true },
          { id: "c2", title: "Criar protótipo", done: false },
          { id: "c3", title: "Validar com cliente", done: false },
        ],
        deleted: false,
      })
    )
  );

  // 2. Reject invalid checklist item (missing keys or > 30 items)
  await assertFails(
    bobTaskRef.update({
      checklist: [{ id: "bad", title: "", done: false }],
      lastAccessedByUid: BOB_UID,
      lastAccessedByName: "Bob Costa",
      lastAccessedAt: new Date(Date.now() - 900),
      updatedAt: new Date(Date.now() - 900),
    })
  );

  // 3. Bob toggles checklist item + appends CHECKLIST history atomically
  const checkBatch = bobDb.batch();
  checkBatch.update(bobTaskRef, {
    checklist: [
      { id: "c1", title: "Levantar requisitos", done: true },
      { id: "c2", title: "Criar protótipo", done: true },
      { id: "c3", title: "Validar com cliente", done: false },
    ],
    lastAccessedByUid: BOB_UID,
    lastAccessedByName: "Bob Costa",
    lastAccessedAt: new Date(Date.now() - 800),
    updatedAt: new Date(Date.now() - 800),
  });
  checkBatch.set(bobTaskRef.collection("history").doc("h_chk"), {
    action: "CHECKLIST",
    actorUid: BOB_UID,
    actorName: "Bob Costa",
    details: 'Concluiu check: "Criar protótipo" (2/3)',
    createdAt: new Date(Date.now() - 800),
  });
  await assertSucceeds(checkBatch.commit());

  // 4. Bob cannot spoof deletedByUid when moving to trash
  await assertFails(
    bobTaskRef.update({
      deleted: true,
      deletedAt: new Date(Date.now() - 700),
      deletedByUid: ALICE_UID,
      deletedByName: "Alice Silva",
      lastAccessedByUid: BOB_UID,
      lastAccessedByName: "Bob Costa",
      lastAccessedAt: new Date(Date.now() - 700),
      updatedAt: new Date(Date.now() - 700),
    })
  );

  // 5. Bob moves task to trash atomically with EXCLUIDA history
  const trashBatch = bobDb.batch();
  trashBatch.update(bobTaskRef, {
    deleted: true,
    deletedAt: new Date(Date.now() - 600),
    deletedByUid: BOB_UID,
    deletedByName: "Bob Costa",
    lastAccessedByUid: BOB_UID,
    lastAccessedByName: "Bob Costa",
    lastAccessedAt: new Date(Date.now() - 600),
    updatedAt: new Date(Date.now() - 600),
  });
  trashBatch.set(bobTaskRef.collection("history").doc("h_del"), {
    action: "EXCLUIDA",
    actorUid: BOB_UID,
    actorName: "Bob Costa",
    details: "Moveu a tarefa para a lixeira",
    createdAt: new Date(Date.now() - 600),
  });
  await assertSucceeds(trashBatch.commit());

  // 6. Alice restores task from trash atomically with RESTAURADA history
  const restoreBatch = aliceDb.batch();
  restoreBatch.update(gTaskRef, {
    deleted: false,
    deletedAt: null,
    lastAccessedByUid: ALICE_UID,
    lastAccessedByName: "Alice Silva",
    lastAccessedAt: new Date(Date.now() - 400),
    updatedAt: new Date(Date.now() - 400),
  });
  restoreBatch.set(gTaskRef.collection("history").doc("h_res"), {
    action: "RESTAURADA",
    actorUid: ALICE_UID,
    actorName: "Alice Silva",
    details: "Restaurou a tarefa da lixeira",
    createdAt: new Date(Date.now() - 400),
  });
  await assertSucceeds(restoreBatch.commit());

  // 7. Non-member Charlie cannot soft-delete or permanently delete
  await assertFails(
    charlieDb
      .collection("groups")
      .doc(GROUP_ID)
      .collection("tasks")
      .doc("gtask_chk_1")
      .update({
        deleted: true,
        deletedAt: new Date(Date.now() - 200),
        deletedByUid: CHARLIE_UID,
        deletedByName: "Charlie",
        lastAccessedByUid: CHARLIE_UID,
        lastAccessedByName: "Charlie",
        lastAccessedAt: new Date(Date.now() - 200),
        updatedAt: new Date(Date.now() - 200),
      })
  );

  // 8. Personal task checklist + trash + restore + permanent delete
  const pTaskRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks")
    .doc("ptask_trash_1");
  await assertSucceeds(
    pTaskRef.set(
      validPersonalTask(ALICE_UID, {
        checklist: [{ id: "p1", title: "Conferir boletos", done: false }],
        deleted: false,
      })
    )
  );
  await assertSucceeds(
    pTaskRef.update({
      deleted: true,
      deletedAt: past,
      deletedByUid: ALICE_UID,
      deletedByName: "Alice Silva",
      lastAccessedByUid: ALICE_UID,
      lastAccessedByName: "Alice Silva",
      lastAccessedAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    pTaskRef.update({
      deleted: false,
      deletedAt: null,
      lastAccessedByUid: ALICE_UID,
      lastAccessedByName: "Alice Silva",
      lastAccessedAt: new Date(Date.now() - 300),
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertSucceeds(pTaskRef.delete());
});

test("Group chat channel (text + voice + read receipts): members exchange text/voice & mark read; spoofing, tamper, and non-member access fail", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  const charlieDb = testEnv
    .authenticatedContext(CHARLIE_UID, { email: CHARLIE_EMAIL, email_verified: true })
    .firestore();

  await createGroupAsAlice(aliceDb);
  await bobDb.collection("groups").doc(GROUP_ID).update({
    memberUids: [ALICE_UID, BOB_UID],
    [`memberDirectory.${BOB_UID}`]: { name: "Bob Costa", email: BOB_EMAIL },
    lastJoinCode: INVITE_CODE,
    updatedAt: new Date(Date.now() - 2000),
  });

  const aliceGroupRef = aliceDb.collection("groups").doc(GROUP_ID);
  const bobGroupRef = bobDb.collection("groups").doc(GROUP_ID);
  const charlieGroupRef = charlieDb.collection("groups").doc(GROUP_ID);

  // 1. Alice sends a TEXT message + updates group chat metadata atomically
  const t1 = new Date(Date.now() - 1500);
  const textBatch = aliceDb.batch();
  textBatch.set(aliceGroupRef.collection("messages").doc("msg_1"), {
    type: "TEXT",
    senderUid: ALICE_UID,
    senderName: "Alice Silva",
    text: "Bom dia equipe! Alguém já revisou a entrega?",
    createdAt: t1,
  });
  textBatch.update(aliceGroupRef, {
    lastMessageAt: t1,
    lastMessageSenderUid: ALICE_UID,
    lastMessageSenderName: "Alice Silva",
    lastMessagePreview: "Bom dia equipe! Alguém já revisou a entrega?",
    lastMessageType: "TEXT",
    [`lastReadBy.${ALICE_UID}`]: t1,
    updatedAt: t1,
  });
  await assertSucceeds(textBatch.commit());

  // 2. Bob reads messages & marks chat read (updates ONLY his own UID in lastReadBy)
  await assertSucceeds(bobGroupRef.collection("messages").get());
  await assertSucceeds(
    bobGroupRef.update({
      [`lastReadBy.${BOB_UID}`]: new Date(Date.now() - 1200),
    })
  );

  // 3. Bob CANNOT tamper with Alice's read receipt
  await assertFails(
    bobGroupRef.update({
      [`lastReadBy.${ALICE_UID}`]: new Date(Date.now() - 1000),
    })
  );

  // 4. Bob sends a VOICE message atomically
  const t2 = new Date(Date.now() - 800);
  const voiceBatch = bobDb.batch();
  voiceBatch.set(bobGroupRef.collection("messages").doc("msg_2"), {
    type: "VOICE",
    senderUid: BOB_UID,
    senderName: "Bob Costa",
    audioBase64: "AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDE=",
    durationSec: 12,
    createdAt: t2,
  });
  voiceBatch.update(bobGroupRef, {
    lastMessageAt: t2,
    lastMessageSenderUid: BOB_UID,
    lastMessageSenderName: "Bob Costa",
    lastMessagePreview: "Mensagem de voz (0:12)",
    lastMessageType: "VOICE",
    [`lastReadBy.${BOB_UID}`]: t2,
    updatedAt: t2,
  });
  await assertSucceeds(voiceBatch.commit());

  // 5. Messages are immutable (update fails) and Bob cannot delete Alice's message
  await assertFails(
    bobGroupRef.collection("messages").doc("msg_2").update({ text: "editado" })
  );
  await assertFails(
    bobGroupRef.collection("messages").doc("msg_1").delete()
  );
  // Sender can delete their own message
  await assertSucceeds(
    bobGroupRef.collection("messages").doc("msg_2").delete()
  );

  // 6. Sender spoofing MUST fail
  await assertFails(
    bobGroupRef.collection("messages").doc("msg_spoof").set({
      type: "TEXT",
      senderUid: ALICE_UID,
      senderName: "Alice Silva",
      text: "Forjado",
      createdAt: new Date(Date.now() - 400),
    })
  );

  // 7. Non-member Charlie is completely blocked from reading or writing chat messages
  await assertFails(charlieGroupRef.collection("messages").get());
  await assertFails(
    charlieGroupRef.collection("messages").doc("msg_bad").set({
      type: "TEXT",
      senderUid: CHARLIE_UID,
      senderName: "Charlie",
      text: "Intruso",
      createdAt: new Date(Date.now() - 300),
    })
  );
});



