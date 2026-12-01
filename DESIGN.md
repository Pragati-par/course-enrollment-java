# Design Specification: Single-Offering Course Enrollment & FIFO Waitlist

## 1. Service Boundary

### In Scope
`EnrollmentService` manages enrollment, dropping, eligibility checks, and FIFO waitlist promotion for **one course offering** in memory:
- Enforcing bounded seat capacity (`capacity >= 1`).
- Verifying learner eligibility (`ACTIVE` status + completed prerequisites) before enrollment or promotion.
- Maintaining a single-entry guarantee across `enrolled` and `waitlist`.
- Managing a FIFO waitlist when the offering is full and promoting the earliest eligible learner when an enrolled learner drops.
- Returning structured, immutable results (`OperationResult`) and leaving state untouched on invalid or no-op requests.

### Explicitly Out of Scope
- Frontend UI, course catalog, multi-course/multi-term registration, payments, identity/auth integrations, external database, deployment infrastructure, and configurable policy engines.

---

## 2. Data Model & API Design

### Domain Models (In-Memory)
- **`Learner`** (`src/enrollment/Learner.java`)
  - `id: String` (non-blank, trimmed, unique)
  - `name: String`
  - `status: LearnerStatus` (`ACTIVE | HOLD_ACADEMIC | HOLD_ADMINISTRATIVE | INACTIVE`)
  - `completedCourses: Set<String>`
- **`CourseOffering`** (`src/enrollment/CourseOffering.java`)
  - `courseId: String` (non-blank, trimmed)
  - `title: String`
  - `capacity: int` (fixed integer `>= 1`)
  - `requiredPrerequisites: Set<String>`
  - `enrolled: LinkedHashSet<String>` (current seat holders; `enrolledCount = enrolled.size()`)
  - `waitlist: ArrayList<String>` (strict FIFO queue; index `0` is earliest joined)
  - `dropped: HashSet<String>` (learners who explicitly dropped and have not re-enrolled/re-waitlisted; distinguishes `ALREADY_DROPPED` from `NOT_FOUND`)
  - `waitlistRemovals: ArrayList<WaitlistRemovalRecord>` (audit trail of ineligible learners removed during promotion scans)
- **Immutable Value Records**
  - `WaitlistRemovalRecord(String learnerId, String reason)`
  - `EligibilityCheck(boolean eligible, List<String> reasons)`
  - `OfferingState(courseId, title, capacity, enrolledCount, availableSeats, requiredPrerequisites, enrolled, waitlist, waitlistPolicy, waitlistRemovals)`
  - `OperationResult(status, message, courseId, learnerId, promotedLearnerId, waitlistPosition, stateChanged, removedIneligibleWaitlisted)`

### Service API (`src/enrollment/EnrollmentService.java`)

| Method | Behavior |
| --- | --- |
| `enroll(courseId, learnerId) -> OperationResult` | Validates IDs -> enforces single-entry idempotency -> evaluates eligibility -> enrolls if `enrolledCount < capacity`, otherwise appends to back of FIFO waitlist. |
| `drop(courseId, learnerId) -> OperationResult` | Validates IDs -> if enrolled, removes seat and runs Policy B promotion scan; if waitlisted, removes from queue only (no promotion); otherwise returns `ALREADY_DROPPED` or `NOT_FOUND`. |
| `checkEligibility(learner) -> EligibilityCheck` | Checks `status == ACTIVE` and `completedCourses.containsAll(requiredPrerequisites)`. |
| `getState() -> OfferingState` | Returns an immutable point-in-time snapshot of the offering. |
| `getLearners() -> Collection<Learner>` | Returns an immutable snapshot list of registered learners. |
| `addLearner / setLearnerStatus / grantCompletedCourse / revokeCompletedCourse` | In-memory store helpers for registering learners and simulating status/credit changes. |

### Operation Result Statuses (`OperationStatus`)

| Status | Trigger | `stateChanged` |
| --- | --- | --- |
| `ENROLLED` | Eligible learner takes an open seat (`enrolledCount < capacity`). | `true` |
| `WAITLISTED` | Eligible learner appended to FIFO waitlist (`enrolledCount == capacity`). | `true` |
| `ALREADY_ENROLLED` | Learner already in `enrolled` (idempotent no-op). | `false` |
| `ALREADY_WAITLISTED` | Learner already in `waitlist`; preserves queue position (idempotent no-op). | `false` |
| `INELIGIBLE` | Learner is not `ACTIVE` or lacks one or more `requiredPrerequisites`. | `false` |
| `DROPPED` | Learner removed from `enrolled` (with optional promotion) or from `waitlist`. | `true` |
| `NOT_FOUND` | Drop requested for a known learner who is neither enrolled, waitlisted, nor previously dropped. | `false` |
| `ALREADY_DROPPED` | Repeated drop for a learner already dropped since their last enrollment/waitlisting. | `false` |
| `INVALID_REQUEST` | Null/blank or unknown `courseId` or `learnerId`. | `false` |

---

## 3. Enrollment, Capacity & State-Integrity Invariants

Every operation preserves the following invariants:
1. **Bounded capacity**: `0 <= enrolled.size() <= capacity` at all times (`capacity >= 1`).
2. **Disjoint membership (single-entry)**: `enrolled ∩ waitlist = ∅`, and `waitlist` contains no duplicate learner IDs.
3. **Eligibility gate**: No ineligible learner can enter `enrolled` or `waitlist` via `enroll`, nor be promoted into `enrolled` via `drop`.
4. **Idempotency & zero side effects on rejection**: Any result with `stateChanged == false` (`ALREADY_ENROLLED`, `ALREADY_WAITLISTED`, `INELIGIBLE`, `NOT_FOUND`, `ALREADY_DROPPED`, `INVALID_REQUEST`) leaves `enrolled`, `waitlist`, `dropped`, and `waitlistRemovals` completely unchanged.
5. **Seat conservation on drop**:
   - Dropping an enrolled learner either keeps `enrolledCount == capacity` (if an eligible waitlisted learner is promoted) or decrements `enrolledCount` by exactly 1 (if the waitlist is empty or all waitlisted learners are ineligible).
   - Dropping a waitlisted learner never changes `enrolledCount` and never triggers promotion.
   - A duplicate drop (`ALREADY_DROPPED`) never frees a second seat or triggers a second promotion.

---

## 4. Waitlist Promotion Rule (Policy B — Skip and Remove)

Policy B (`SKIP_AND_REMOVE`) is applied consistently on every enrolled-learner drop without a configurable policy engine:

1. Remove the dropping learner from `enrolled` and record them in `dropped`.
2. While `waitlist` is non-empty:
   - Pop the head learner (`index 0`, earliest joined).
   - Re-evaluate `checkEligibility(candidate)` against current status and completed prerequisites.
   - **If eligible**: add to `enrolled`, clear from `dropped`, set `promotedLearnerId = candidateId`, and stop scanning (the freed seat is now filled).
   - **If ineligible**: do not re-insert into `waitlist`; append `WaitlistRemovalRecord(candidateId, reasons)` to both `offering.waitlistRemovals` and `OperationResult.removedIneligibleWaitlisted`, and continue scanning the next learner in FIFO order.
3. If the loop exhausts `waitlist` without finding an eligible learner, `promotedLearnerId` is `null` and the freed seat stays open (`enrolledCount == capacity - 1`).

**Notes on Policy B behavior**:
- Learners behind the promoted learner are not inspected during that scan and remain in their relative FIFO order.
- A learner removed for ineligibility is **not** added to `dropped` (a subsequent `drop` returns `NOT_FOUND`, not `ALREADY_DROPPED`). If they later regain eligibility, they must call `enroll` again (joining an open seat or the back of the waitlist).

---

## 5. Concurrency & Persistence Approach

### Persistence
- **In-memory store only**: All state lives in heap collections inside `CourseOffering` and `EnrollmentService` for the lifetime of the JVM process. No database or external storage is added, matching the bounded prototype scope.

### Concurrency
- **Single private fair lock (`ReentrantLock(true)`)** inside `EnrollmentService`:
  - Every public read (`getState`, `getLearners`, `checkEligibility`) and write (`enroll`, `drop`, `addLearner`, `setLearnerStatus`, `grantCompletedCourse`, `revokeCompletedCourse`) acquires the lock in a `try / finally` block.
  - Because `enroll` and `drop` + promotion execute atomically under the lock, racing threads cannot oversubscribe capacity, duplicate waitlist entries, double-promote a waitlisted learner, or observe torn state.
  - `fair = true` provides approximate arrival-order acquisition under contention, aligning with FIFO waitlist semantics.
  - `getState()` and `getLearners()` return immutable copies (`List.copyOf(...)`) taken under the lock so callers can iterate snapshots safely after lock release.
- **Evolution path (out of current scope)**: If persisted to a relational database in the future, the in-memory lock maps cleanly to a single row-level transaction lock (`SELECT ... FOR UPDATE` on the course offering row) wrapping the same validation, capacity check, and FIFO promotion query.

---

## 6. Key Assumptions & Tradeoffs

| Topic | Decision / Assumption | Tradeoff |
| --- | --- | --- |
| **Ineligible waitlisted policy** | **Policy B — Skip and Remove** (`SKIP_AND_REMOVE`), hardcoded consistently. | Simpler queue management and avoids stale/blocked entries piling up at the front of the waitlist, at the cost of learners losing their original FIFO position if a hold is temporary (unlike Policy A — Skip and Retain). |
| **Promotion trigger** | Promotion scans run synchronously **only** when an enrolled learner drops. | Keeps state transitions simple and deterministic; lifting a hold or adding a prerequisite does not trigger background/asynchronous backfill. |
| **Duplicate drop distinction** | Track a `dropped` set per offering to distinguish `ALREADY_DROPPED` from `NOT_FOUND`; clear entry on re-enrollment. | Minimal memory overhead (`O(unique dropped learners)`) to give callers exact idempotency feedback without full event sourcing. |
| **Idempotency check order** | `enroll` checks `ALREADY_ENROLLED` / `ALREADY_WAITLISTED` before re-running eligibility. | Preserves strict idempotency (calling `enroll` again while already waitlisted never mutates state, even if a hold was placed). |
| **Lock granularity** | One fair `ReentrantLock` per `EnrollmentService` (single offering). | Zero deadlock risk and trivial reasoning about multi-collection invariants; completely proportionate since the service owns a single offering. |
| **Waitlist data structure** | `ArrayList<String>` with `remove(0)` / `indexOf` / `remove(index)`. | Simple and fast (`O(n)`) for single-offering waitlist sizes (tens to low hundreds); could be replaced with a `LinkedHashSet` if waitlists ever scaled to tens of thousands. |

---

## 7. Verification

The specification is verified by 21 automated tests in `test/enrollment/EnrollmentServiceTest.java`:
- **AC 1 & AC 4 (Capacity & Prerequisites)**: bounded capacity validation, open-seat enrollment, missing-prerequisite rejection (open & full), hold/inactive rejection, zero-prerequisite offering.
- **AC 2 & AC 3 (Waitlist & FIFO Promotion)**: waitlisting at full capacity, single-entry idempotency, FIFO promotion, consecutive drops promoting in order, waitlisted-learner drop without promotion, re-enrollment after drop.
- **AC 4 (Policy B — Skip and Remove)**: policy reporting, hold-triggered removal with reason recording, revoked-prerequisite removal with reason recording, all-ineligible waitlist clearing leaving seat open.
- **AC 5 (Invalid Requests & Integrity)**: blank/null/unknown IDs, `NOT_FOUND` drop, `ALREADY_DROPPED` duplicate drops (enrolled & waitlisted), drop on empty waitlist.
- **Concurrency**: 30 racing `enroll` + duplicate-`enroll` threads and 15 racing `drop` + duplicate-`drop` threads verifying exact capacity, single-entry, and unique promotion invariants.
