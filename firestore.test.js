const { initializeTestEnvironment, assertFails, assertSucceeds } = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

const PROJECT_ID = "demo-no-project";
let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync("firestore.rules", "utf8"),
      host: "127.0.0.1",
      port: 8085,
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

const userAlice = { uid: "user_alice", email: "alice@example.com", email_verified: true };
const userBob = { uid: "user_bob", email: "bob@example.com", email_verified: true };
const userCharlie = { uid: "user_charlie", email: "charlie@example.com", email_verified: true };
const unverifiedUser = { uid: "user_unverified", email: "unverified@example.com", email_verified: false };

test("unauthenticated or unverified requests are denied", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc("user_alice").get());
  await assertFails(unauthDb.collection("projects").doc("proj_1").get());

  const unverifiedDb = testEnv.authenticatedContext(unverifiedUser.uid, {
    email: unverifiedUser.email,
    email_verified: false,
  }).firestore();
  await assertFails(unverifiedDb.collection("users").doc(unverifiedUser.uid).get());
});

test("users collection: user can read/write only their own document", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();

  // Alice creates own profile
  await assertSucceeds(
    aliceDb.collection("users").doc(userAlice.uid).set({
      displayName: "Alice",
      email: "alice@example.com",
      createdAt: new Date(),
      lastLoginAt: new Date(),
      fcmTokens: [],
    })
  );

  // Alice reads own profile
  await assertSucceeds(aliceDb.collection("users").doc(userAlice.uid).get());

  // Alice cannot read or write Bob's profile
  await assertFails(aliceDb.collection("users").doc(userBob.uid).get());
  await assertFails(
    aliceDb.collection("users").doc(userBob.uid).set({
      displayName: "Bob Fake",
      email: "bob@example.com",
      createdAt: new Date(),
      lastLoginAt: new Date(),
    })
  );
});

test("projects collection: create enforces adminUid and memberUids == [uid]", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();

  // Valid creation
  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_1").set({
      name: "Solar Project",
      adminUid: userAlice.uid,
      memberUids: [userAlice.uid],
      members: {
        [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
      },
      createdAt: new Date(),
    })
  );

  // Invalid: adminUid does not match auth.uid
  await assertFails(
    aliceDb.collection("projects").doc("proj_2").set({
      name: "Wind Project",
      adminUid: userBob.uid,
      memberUids: [userAlice.uid],
      members: {
        [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
      },
      createdAt: new Date(),
    })
  );

  // Invalid: memberUids contains other members at creation
  await assertFails(
    aliceDb.collection("projects").doc("proj_3").set({
      name: "Hydro Project",
      adminUid: userAlice.uid,
      memberUids: [userAlice.uid, userBob.uid],
      members: {
        [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
        [userBob.uid]: { name: "Bob", email: "bob@example.com", role: "member" },
      },
      createdAt: new Date(),
    })
  );
});

test("projects collection: read and hard-delete enforcement", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();

  await aliceDb.collection("projects").doc("proj_1").set({
    name: "Solar Project",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    createdAt: new Date(),
  });

  const bobDb = testEnv.authenticatedContext(userBob.uid, {
    email: userBob.email,
    email_verified: true,
  }).firestore();

  // Member Alice can read
  await assertSucceeds(aliceDb.collection("projects").doc("proj_1").get());

  // Non-member Bob cannot read or delete
  await assertFails(bobDb.collection("projects").doc("proj_1").get());
  await assertFails(bobDb.collection("projects").doc("proj_1").delete());

  // Project member Alice can delete project
  await assertSucceeds(aliceDb.collection("projects").doc("proj_1").delete());
});

test("invites collection: admin invites, non-admin denied, invited user reads and accepts", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(userBob.uid, {
    email: userBob.email,
    email_verified: true,
  }).firestore();
  const charlieDb = testEnv.authenticatedContext(userCharlie.uid, {
    email: userCharlie.email,
    email_verified: true,
  }).firestore();

  // Alice creates project
  await aliceDb.collection("projects").doc("proj_1").set({
    name: "Solar Project",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    createdAt: new Date(),
  });

  // Bob (not admin) cannot create invite
  await assertFails(
    bobDb.collection("invites").doc("proj_1_charlie@example.com").set({
      projectId: "proj_1",
      projectName: "Solar Project",
      invitedEmail: "charlie@example.com",
      invitedByUid: userBob.uid,
      invitedByName: "Bob",
      status: "pending",
      createdAt: new Date(),
    })
  );

  // Alice (admin) creates invite for Bob
  await assertSucceeds(
    aliceDb.collection("invites").doc("proj_1_bob@example.com").set({
      projectId: "proj_1",
      projectName: "Solar Project",
      invitedEmail: "bob@example.com",
      invitedByUid: userAlice.uid,
      invitedByName: "Alice",
      status: "pending",
      createdAt: new Date(),
    })
  );

  // Bob reads his invite
  await assertSucceeds(bobDb.collection("invites").doc("proj_1_bob@example.com").get());

  // Charlie (stranger) cannot read Bob's invite
  await assertFails(charlieDb.collection("invites").doc("proj_1_bob@example.com").get());

  // Bob accepts invite and joins project
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_1").update({
      memberUids: [userAlice.uid, userBob.uid],
      "members.user_bob": { name: "Bob", email: "bob@example.com", role: "member" },
    })
  );

  await assertSucceeds(
    bobDb.collection("invites").doc("proj_1_bob@example.com").update({
      status: "accepted",
    })
  );

  // Bob is now a member and can read the project
  await assertSucceeds(bobDb.collection("projects").doc("proj_1").get());
});

test("joining project: uninvited user cannot join; invited user cannot join as admin", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const charlieDb = testEnv.authenticatedContext(userCharlie.uid, {
    email: userCharlie.email,
    email_verified: true,
  }).firestore();

  await aliceDb.collection("projects").doc("proj_1").set({
    name: "Solar Project",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    createdAt: new Date(),
  });

  // Charlie has no invite, cannot join
  await assertFails(
    charlieDb.collection("projects").doc("proj_1").update({
      memberUids: [userAlice.uid, userCharlie.uid],
      "members.user_charlie": { name: "Charlie", email: "charlie@example.com", role: "member" },
    })
  );

  // Admin invites Charlie
  await aliceDb.collection("invites").doc("proj_1_charlie@example.com").set({
    projectId: "proj_1",
    projectName: "Solar Project",
    invitedEmail: "charlie@example.com",
    invitedByUid: userAlice.uid,
    invitedByName: "Alice",
    status: "pending",
    createdAt: new Date(),
  });

  // Charlie cannot join as 'admin' role
  await assertFails(
    charlieDb.collection("projects").doc("proj_1").update({
      memberUids: [userAlice.uid, userCharlie.uid],
      "members.user_charlie": { name: "Charlie", email: "charlie@example.com", role: "admin" },
    })
  );
});

test("expenses subcollection: CRUD and invariants", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const charlieDb = testEnv.authenticatedContext(userCharlie.uid, {
    email: userCharlie.email,
    email_verified: true,
  }).firestore();

  await aliceDb.collection("projects").doc("proj_1").set({
    name: "Solar Project",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    createdAt: new Date(),
  });

  const now = new Date();

  // Valid expense creation by member Alice
  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_1").set({
      supplierName: "Apex Cement",
      supplierPhone: "9876543210",
      amount: 45000,
      date: now,
      paidByUid: userAlice.uid,
      enteredByUid: userAlice.uid,
      note: "50 bags cement",
      attachments: [],
      isDeleted: false,
      deletedByUid: null,
      deletedAt: null,
      createdAt: now,
      updatedAt: now,
      updatedByUid: userAlice.uid,
    })
  );

  // Non-member Charlie cannot read or create expense
  await assertFails(
    charlieDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_1").get()
  );
  await assertFails(
    charlieDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_2").set({
      supplierName: "Bricks Inc",
      amount: 10000,
      date: now,
      paidByUid: userAlice.uid,
      enteredByUid: userCharlie.uid,
      updatedByUid: userCharlie.uid,
      isDeleted: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Member cannot create expense with amount <= 0
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_invalid_amount").set({
      supplierName: "Apex Cement",
      amount: 0,
      date: now,
      paidByUid: userAlice.uid,
      enteredByUid: userAlice.uid,
      updatedByUid: userAlice.uid,
      isDeleted: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Member cannot set enteredByUid to someone else
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_invalid_enterer").set({
      supplierName: "Apex Cement",
      amount: 5000,
      date: now,
      paidByUid: userAlice.uid,
      enteredByUid: userBob.uid,
      updatedByUid: userAlice.uid,
      isDeleted: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid expense update
  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_1").update({
      amount: 48000,
      updatedAt: new Date(),
      updatedByUid: userAlice.uid,
    })
  );

  // Invalid update: attempting to change enteredByUid
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_1").update({
      enteredByUid: userBob.uid,
      updatedAt: new Date(),
      updatedByUid: userAlice.uid,
    })
  );

  // Soft delete is allowed via update
  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_1").update({
      isDeleted: true,
      deletedByUid: userAlice.uid,
      deletedAt: new Date(),
      updatedAt: new Date(),
      updatedByUid: userAlice.uid,
    })
  );

  // Hard delete is forbidden
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("expenses").doc("exp_1").delete()
  );
});

test("audit subcollection: tag audits append-only for members, expense audits denied for clients, no update or delete", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const charlieDb = testEnv.authenticatedContext(userCharlie.uid, {
    email: userCharlie.email,
    email_verified: true,
  }).firestore();

  await aliceDb.collection("projects").doc("proj_1").set({
    name: "Solar Project",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    tags: ["cement", "stone"],
    createdAt: new Date(Date.now() - 5000),
  });

  const now = new Date(Date.now() - 1000);

  // Client cannot directly create an expense audit entry (Cloud Functions only)
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("audit").doc("audit_exp_1").set({
      action: "created",
      entityType: "expense",
      entityId: "exp_1",
      actorUid: userAlice.uid,
      actorName: "Alice",
      timestamp: now,
      summary: "Alice added ₹45,000 to Apex Cement",
      changes: {},
      snapshot: { amount: 45000 },
    })
  );

  // Member Alice CAN append a valid tag audit entry
  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_1").set({
      action: "updated",
      entityType: "tag",
      entityId: "stone",
      actorUid: userAlice.uid,
      actorName: "Alice",
      timestamp: now,
      summary: "Alice renamed tag #stone to #granite across 3 entries",
      changes: { tag: { from: "stone", to: "granite" } },
      snapshot: { oldName: "stone", newName: "granite", affectedEntries: 3 },
    })
  );

  // Alice cannot spoof actorUid or pass future timestamp
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_spoof").set({
      action: "deleted",
      entityType: "tag",
      entityId: "cement",
      actorUid: userBob.uid,
      actorName: "Bob",
      timestamp: now,
      summary: "Spoofed actor",
    })
  );
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_future").set({
      action: "deleted",
      entityType: "tag",
      entityId: "cement",
      actorUid: userAlice.uid,
      actorName: "Alice",
      timestamp: new Date(Date.now() + 60000),
      summary: "Future timestamp",
    })
  );

  // Alice can read audit trail
  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_1").get()
  );

  // Non-member Charlie cannot read or create tag audit entry
  await assertFails(
    charlieDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_1").get()
  );
  await assertFails(
    charlieDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_2").set({
      action: "deleted",
      entityType: "tag",
      entityId: "cement",
      actorUid: userCharlie.uid,
      actorName: "Charlie",
      timestamp: now,
      summary: "Tampered tag audit entry",
    })
  );

  // Nobody can update audit entries
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_1").update({
      summary: "Modified summary",
    })
  );

  // Nobody can delete audit entries
  await assertFails(
    aliceDb.collection("projects").doc("proj_1").collection("audit").doc("audit_tag_1").delete()
  );
});

test("invites management: cancel by admin, delete by non-admin denied, decline by invitee", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(userBob.uid, {
    email: userBob.email,
    email_verified: true,
  }).firestore();
  const charlieDb = testEnv.authenticatedContext(userCharlie.uid, {
    email: userCharlie.email,
    email_verified: true,
  }).firestore();

  await aliceDb.collection("projects").doc("proj_1").set({
    name: "Solar Project",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    createdAt: new Date(),
  });

  // Admin invites Bob
  await aliceDb.collection("invites").doc("proj_1_bob@example.com").set({
    projectId: "proj_1",
    projectName: "Solar Project",
    invitedEmail: "bob@example.com",
    invitedByUid: userAlice.uid,
    invitedByName: "Alice",
    status: "pending",
    createdAt: new Date(),
  });

  // Non-admin Charlie cannot delete the invite
  await assertFails(
    charlieDb.collection("invites").doc("proj_1_bob@example.com").delete()
  );

  // Bob cannot delete the invite (only update status or admin can delete)
  await assertFails(
    bobDb.collection("invites").doc("proj_1_bob@example.com").delete()
  );

  // Bob can decline the invite
  await assertSucceeds(
    bobDb.collection("invites").doc("proj_1_bob@example.com").update({
      status: "declined",
    })
  );

  // Admin can cancel/delete a pending invite
  await aliceDb.collection("invites").doc("proj_1_charlie@example.com").set({
    projectId: "proj_1",
    projectName: "Solar Project",
    invitedEmail: "charlie@example.com",
    invitedByUid: userAlice.uid,
    invitedByName: "Alice",
    status: "pending",
    createdAt: new Date(),
  });

  await assertSucceeds(
    aliceDb.collection("invites").doc("proj_1_charlie@example.com").delete()
  );
});

test("project updates: non-admin member can update name but cannot modify members or adminUid", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(userBob.uid, {
    email: userBob.email,
    email_verified: true,
  }).firestore();

  // Alice creates project (only herself in memberUids)
  await aliceDb.collection("projects").doc("proj_1").set({
    name: "Solar Project",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    createdAt: new Date(),
  });

  // Admin Alice adds Bob as a member
  await aliceDb.collection("projects").doc("proj_1").update({
    memberUids: [userAlice.uid, userBob.uid],
    "members.user_bob": { name: "Bob", email: "bob@example.com", role: "member" },
  });

  // Bob updates project name: allowed because members and memberUids and adminUid are untouched
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_1").update({
      name: "Solar Project Updated by Bob",
    })
  );

  // Bob tries to make himself admin: denied
  await assertFails(
    bobDb.collection("projects").doc("proj_1").update({
      adminUid: userBob.uid,
    })
  );

  // Bob tries to remove Alice from members: denied
  await assertFails(
    bobDb.collection("projects").doc("proj_1").update({
      memberUids: [userBob.uid],
    })
  );
});

test("project and expense tags: any member can create/rename/delete tags; invalid tags rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(userBob.uid, {
    email: userBob.email,
    email_verified: true,
  }).firestore();
  const charlieDb = testEnv.authenticatedContext(userCharlie.uid, {
    email: userCharlie.email,
    email_verified: true,
  }).firestore();

  const now = new Date(Date.now() - 2000);

  // Alice creates project and adds Bob as member
  await aliceDb.collection("projects").doc("proj_tags").set({
    name: "Site A",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    tags: ["cement"],
    createdAt: now,
  });
  await aliceDb.collection("projects").doc("proj_tags").update({
    memberUids: [userAlice.uid, userBob.uid],
    "members.user_bob": { name: "Bob", email: "bob@example.com", role: "member" },
  });

  // Non-admin member Bob can add, rename, and delete project tags
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_tags").update({
      tags: ["cement", "labour", "stone"],
    })
  );
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_tags").update({
      tags: ["cement", "labour", "granite"],
    })
  );
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_tags").update({
      tags: ["cement", "labour"],
    })
  );

  // Non-member Charlie cannot update project tags
  await assertFails(
    charlieDb.collection("projects").doc("proj_tags").update({
      tags: ["hacked"],
    })
  );

  // Invalid tags type rejected on project
  await assertFails(
    bobDb.collection("projects").doc("proj_tags").update({
      tags: "not-a-list",
    })
  );

  // Expense with valid tags succeeds
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_tags").collection("expenses").doc("exp_tagged").set({
      supplierName: "Raju & Sons",
      amount: 18000,
      date: now,
      paidByUid: userBob.uid,
      enteredByUid: userBob.uid,
      updatedByUid: userBob.uid,
      type: "GAVE",
      paymentMode: "UPI",
      tags: ["labour", "stone"],
      attachments: [],
      isDeleted: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Expense update replacing renamed tag succeeds
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_tags").collection("expenses").doc("exp_tagged").update({
      tags: ["labour", "granite"],
      updatedAt: new Date(Date.now() - 500),
      updatedByUid: userBob.uid,
    })
  );

  // Expense with > 20 tags rejected
  const tooManyTags = Array.from({ length: 21 }, (_, i) => `tag${i}`);
  await assertFails(
    bobDb.collection("projects").doc("proj_tags").collection("expenses").doc("exp_tagged").update({
      tags: tooManyTags,
      updatedAt: new Date(Date.now() - 500),
      updatedByUid: userBob.uid,
    })
  );
});

test("invites re-invite flow: admin can re-invite removed member and declined user; member can re-join", async () => {
  const aliceDb = testEnv.authenticatedContext(userAlice.uid, {
    email: userAlice.email,
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(userBob.uid, {
    email: userBob.email,
    email_verified: true,
  }).firestore();
  const charlieDb = testEnv.authenticatedContext(userCharlie.uid, {
    email: userCharlie.email,
    email_verified: true,
  }).firestore();

  const now = new Date(Date.now() - 2000);

  // 1. Alice creates project
  await aliceDb.collection("projects").doc("proj_reinvite").set({
    name: "Solar Site",
    adminUid: userAlice.uid,
    memberUids: [userAlice.uid],
    members: {
      [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
    },
    createdAt: now,
  });

  // 2. Alice invites Bob
  const bobInviteId = "proj_reinvite_bob@example.com";
  await assertSucceeds(
    aliceDb.collection("invites").doc(bobInviteId).set({
      projectId: "proj_reinvite",
      projectName: "Solar Site",
      invitedEmail: "bob@example.com",
      invitedByUid: userAlice.uid,
      invitedByName: "Alice",
      status: "pending",
      createdAt: now,
    })
  );

  // 3. Bob accepts invite and joins project (leaves invite doc with status: "accepted")
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_reinvite").update({
      memberUids: [userAlice.uid, userBob.uid],
      "members.user_bob": { name: "Bob", email: "bob@example.com", role: "member" },
    })
  );
  await assertSucceeds(
    bobDb.collection("invites").doc(bobInviteId).update({ status: "accepted" })
  );

  // 4. Alice removes Bob from project (without deleting old invite doc — simulates previously removed member)
  await assertSucceeds(
    aliceDb.collection("projects").doc("proj_reinvite").update({
      memberUids: [userAlice.uid],
      members: {
        [userAlice.uid]: { name: "Alice", email: "alice@example.com", role: "admin" },
      },
    })
  );

  // Bob can no longer read the project
  await assertFails(bobDb.collection("projects").doc("proj_reinvite").get());

  // 5. Non-admin Charlie cannot overwrite Bob's invite back to pending
  await assertFails(
    charlieDb.collection("invites").doc(bobInviteId).set({
      projectId: "proj_reinvite",
      projectName: "Solar Site",
      invitedEmail: "bob@example.com",
      invitedByUid: userCharlie.uid,
      invitedByName: "Charlie",
      status: "pending",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Admin cannot forge status "accepted" on an invite update
  await assertFails(
    aliceDb.collection("invites").doc(bobInviteId).set({
      projectId: "proj_reinvite",
      projectName: "Solar Site",
      invitedEmail: "bob@example.com",
      invitedByUid: userAlice.uid,
      invitedByName: "Alice",
      status: "accepted",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Admin cannot change invitedEmail on an existing invite doc
  await assertFails(
    aliceDb.collection("invites").doc(bobInviteId).set({
      projectId: "proj_reinvite",
      projectName: "Solar Site",
      invitedEmail: "charlie@example.com",
      invitedByUid: userAlice.uid,
      invitedByName: "Alice",
      status: "pending",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // 6. Admin Alice CAN re-invite Bob even though the prior accepted invite doc still exists
  await assertSucceeds(
    aliceDb.collection("invites").doc(bobInviteId).set({
      projectId: "proj_reinvite",
      projectName: "Solar Site",
      invitedEmail: "bob@example.com",
      invitedByUid: userAlice.uid,
      invitedByName: "Alice",
      status: "pending",
      createdAt: new Date(Date.now() - 500),
    })
  );

  // 7. Bob can accept the new invite and re-join the project
  await assertSucceeds(
    bobDb.collection("projects").doc("proj_reinvite").update({
      memberUids: [userAlice.uid, userBob.uid],
      "members.user_bob": { name: "Bob", email: "bob@example.com", role: "member" },
    })
  );
  await assertSucceeds(
    bobDb.collection("invites").doc(bobInviteId).update({ status: "accepted" })
  );

  // Bob is a member again and can read the project
  await assertSucceeds(bobDb.collection("projects").doc("proj_reinvite").get());

  // 8. Declined invite can also be re-sent by admin
  const charlieInviteId = "proj_reinvite_charlie@example.com";
  await assertSucceeds(
    aliceDb.collection("invites").doc(charlieInviteId).set({
      projectId: "proj_reinvite",
      projectName: "Solar Site",
      invitedEmail: "charlie@example.com",
      invitedByUid: userAlice.uid,
      invitedByName: "Alice",
      status: "pending",
      createdAt: now,
    })
  );
  await assertSucceeds(
    charlieDb.collection("invites").doc(charlieInviteId).update({ status: "declined" })
  );
  await assertSucceeds(
    aliceDb.collection("invites").doc(charlieInviteId).set({
      projectId: "proj_reinvite",
      projectName: "Solar Site",
      invitedEmail: "charlie@example.com",
      invitedByUid: userAlice.uid,
      invitedByName: "Alice",
      status: "pending",
      createdAt: new Date(Date.now() - 500),
    })
  );
});



