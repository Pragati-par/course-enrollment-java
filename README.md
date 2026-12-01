# Single-Offering Course Enrollment & FIFO Waitlist Prototype (Java)

A zero-dependency Java (JDK 17+) in-memory service, CLI prototype, and automated test suite implementing bounded-capacity enrollment, prerequisite eligibility checks, dropping, and FIFO waitlist promotion for **one course offering**.

## Project Layout

- `src/enrollment/LearnerStatus.java` — `ACTIVE`, `HOLD_ACADEMIC`, `HOLD_ADMINISTRATIVE`, `INACTIVE`.
- `src/enrollment/OperationStatus.java` — Structured result status enum (`ENROLLED`, `WAITLISTED`, `ALREADY_ENROLLED`, `ALREADY_WAITLISTED`, `INELIGIBLE`, `DROPPED`, `NOT_FOUND`, `ALREADY_DROPPED`, `INVALID_REQUEST`).
- `src/enrollment/OperationResult.java` — Immutable record returned by `enroll` and `drop`.
- `src/enrollment/EligibilityCheck.java` — Immutable eligibility evaluation record.
- `src/enrollment/Learner.java` — In-memory learner model (`id`, `name`, `status`, `completedCourses`).
- `src/enrollment/CourseOffering.java` — Single course offering model (`courseId`, `capacity >= 1`, `requiredPrerequisites`, `enrolled`, FIFO `waitlist`).
- `src/enrollment/WaitlistRemovalRecord.java` — Immutable audit record (`learnerId`, `reason`) for ineligible waitlisted learners removed during a scan.
- `src/enrollment/OfferingState.java` — Immutable state snapshot record (including `waitlistRemovals`).
- `src/enrollment/EnrollmentService.java` — Core service implementing `enroll`, `drop`, `checkEligibility`, and FIFO promotion.
- `src/enrollment/CliApp.java` — Interactive CLI and scripted demo (`demo` mode, plus `--capacity <n>`).
- `test/enrollment/EnrollmentServiceTest.java` — Self-contained test suite covering AC 1–AC 5 and invariants.

## Stated Prerequisite & Waitlist Assumptions

1. **Bounded Seat Capacity**: Fixed integer `capacity >= 1`, validated on `CourseOffering` creation. Direct enrollment succeeds only when `enrolledCount < capacity`.
2. **Eligibility / Prerequisite Rule**: A learner is eligible iff they exist in the store with `LearnerStatus.ACTIVE` and their `completedCourses` contains every course ID in `requiredPrerequisites`. Ineligible enrollment attempts return `INELIGIBLE` immediately (neither enrolled nor waitlisted).
3. **Single-Entry Idempotency**: Re-enrolling an already enrolled learner returns `ALREADY_ENROLLED`; re-enrolling an already waitlisted learner returns `ALREADY_WAITLISTED` with their existing 1-based position without modifying state.
4. **Waitlist Policy — Policy B: Skip and Remove (`SKIP_AND_REMOVE`)**: Applied consistently with no configurable policy engine. During a drop-triggered FIFO scan, any waitlisted learner who has become ineligible (non-`ACTIVE` status or missing required prerequisites) is **removed from the waitlist with the reason recorded** (both in the `OperationResult` and in `OfferingState.waitlistRemovals`), and the scan continues to promote the next eligible learner behind them. If all waitlisted learners are ineligible, all are removed with recorded reasons, `enrolledCount` decrements by 1, and the seat stays open. A removed learner who later regains eligibility must call `enroll` again (they do not retain their prior queue position). Dropping a waitlisted learner removes them from the queue only (no seat freed, no promotion).
5. **Invalid Requests & State Integrity**: Unknown/blank course or learner IDs return `INVALID_REQUEST`; dropping someone not enrolled/waitlisted returns `NOT_FOUND`; duplicate drops return `ALREADY_DROPPED` without freeing a second seat or triggering another promotion.

## Build & Run (PowerShell / Terminal)

```powershell
cd C:\Users\parla\.gemini\antigravity\scratch\course-enrollment-java

# Compile main sources and tests
javac -d out src\enrollment\*.java test\enrollment\*.java

# Run automated tests
java -cp out enrollment.EnrollmentServiceTest

# Run scripted demo (default capacity = 15)
java -cp out enrollment.CliApp demo

# Run interactive CLI (default capacity = 15, or override with --capacity)
java -cp out enrollment.CliApp
java -cp out enrollment.CliApp --capacity 5
```
