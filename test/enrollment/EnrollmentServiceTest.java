package enrollment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Zero-dependency automated test suite covering AC 1 through AC 5 and
 * state-integrity invariants.
 */
public final class EnrollmentServiceTest {

    private static int passed = 0;
    private static int failed = 0;

    private static EnrollmentService createFixture(int capacity, List<String> prerequisites) {
        CourseOffering offering = new CourseOffering("CS201", "Data Structures", capacity, prerequisites);
        List<Learner> learners = List.of(
                new Learner("L1", "Ada", LearnerStatus.ACTIVE, List.of("CS101", "MATH101")),
                new Learner("L2", "Grace", LearnerStatus.ACTIVE, List.of("CS101", "MATH101")),
                new Learner("L3", "Alan", LearnerStatus.ACTIVE, List.of("CS101", "MATH101")),
                new Learner("L4", "Katherine", LearnerStatus.ACTIVE, List.of("CS101", "MATH101")),
                new Learner("L5", "Linus", LearnerStatus.ACTIVE, List.of("CS101")),
                new Learner("L6", "Margaret", LearnerStatus.HOLD_ACADEMIC, List.of("CS101", "MATH101")),
                new Learner("L7", "Donald", LearnerStatus.HOLD_ADMINISTRATIVE, List.of("CS101", "MATH101")),
                new Learner("L8", "Barbara", LearnerStatus.INACTIVE, List.of("CS101", "MATH101"))
        );
        return new EnrollmentService(offering, learners);
    }

    private static EnrollmentService createFixture(int capacity) {
        return createFixture(capacity, List.of("CS101", "MATH101"));
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(msg + " — expected: <" + expected + "> but was: <" + actual + ">");
        }
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) {
            throw new AssertionError(msg);
        }
    }

    private static void assertThrows(Class<? extends Throwable> expectedType, Runnable action, String msg) {
        try {
            action.run();
        } catch (Throwable t) {
            if (expectedType.isInstance(t)) {
                return;
            }
            throw new AssertionError(msg + " — expected " + expectedType.getSimpleName() + " but caught " + t);
        }
        throw new AssertionError(msg + " — expected " + expectedType.getSimpleName() + " to be thrown");
    }

    private static void assertInvariants(EnrollmentService service) {
        OfferingState state = service.getState();
        assertTrue(state.enrolledCount() <= state.capacity(), "enrolledCount must not exceed capacity");
        assertEquals(state.enrolled().size(), state.enrolledCount(), "enrolledCount matches enrolled list size");
        assertEquals(state.capacity() - state.enrolledCount(), state.availableSeats(), "availableSeats matches capacity - enrolledCount");

        Set<String> enrolledSet = new HashSet<>(state.enrolled());
        Set<String> waitlistSet = new HashSet<>(state.waitlist());
        assertEquals(state.waitlist().size(), waitlistSet.size(), "waitlist must not contain duplicates");
        for (String id : enrolledSet) {
            assertTrue(!waitlistSet.contains(id), "learner " + id + " cannot be both enrolled and waitlisted");
        }
    }

    private static void runTest(String name, Runnable test) {
        try {
            test.run();
            passed++;
            System.out.println("  PASS: " + name);
        } catch (Throwable t) {
            failed++;
            System.err.println("  FAIL: " + name + " -> " + t.getMessage());
        }
    }

    public static void main(String[] args) {
        System.out.println("Running EnrollmentServiceTest...");

        // AC 1 & AC 4: Capacity & Prerequisite Rules
        runTest("enforces bounded integer capacity >= 1", () -> {
            assertThrows(IllegalArgumentException.class,
                    () -> new CourseOffering("CS201", "DS", 0, List.of()), "capacity 0 rejected");
            assertThrows(IllegalArgumentException.class,
                    () -> new CourseOffering("CS201", "DS", -3, List.of()), "negative capacity rejected");
        });

        runTest("enrolls eligible learners while enrolledCount < capacity", () -> {
            EnrollmentService s = createFixture(2);
            OperationResult r1 = s.enroll("CS201", "L1");
            assertEquals(OperationStatus.ENROLLED, r1.status(), "L1 enrolled");
            assertEquals(true, r1.stateChanged(), "L1 changed state");
            assertEquals(null, r1.promotedLearnerId(), "no promotion on enroll");

            OperationResult r2 = s.enroll("CS201", "L2");
            assertEquals(OperationStatus.ENROLLED, r2.status(), "L2 enrolled");
            assertEquals(List.of("L1", "L2"), s.getState().enrolled(), "enrolled list");
            assertEquals(List.of(), s.getState().waitlist(), "empty waitlist");
            assertInvariants(s);
        });

        runTest("rejects learners missing prerequisites without enrolling or waitlisting", () -> {
            EnrollmentService s = createFixture(1);
            OperationResult openAttempt = s.enroll("CS201", "L5");
            assertEquals(OperationStatus.INELIGIBLE, openAttempt.status(), "L5 ineligible when open");
            assertEquals(false, openAttempt.stateChanged(), "state unchanged");
            assertTrue(openAttempt.message().contains("MATH101"), "message mentions missing prereq");
            assertEquals(List.of(), s.getState().enrolled(), "enrolled untouched");
            assertEquals(List.of(), s.getState().waitlist(), "waitlist untouched");

            s.enroll("CS201", "L1");
            OperationResult fullAttempt = s.enroll("CS201", "L5");
            assertEquals(OperationStatus.INELIGIBLE, fullAttempt.status(), "L5 ineligible when full");
            assertEquals(false, fullAttempt.stateChanged(), "state unchanged when full");
            assertEquals(List.of("L1"), s.getState().enrolled(), "enrolled still L1");
            assertEquals(List.of(), s.getState().waitlist(), "waitlist still empty");
            assertInvariants(s);
        });

        runTest("rejects learners on academic hold, administrative hold, or inactive", () -> {
            EnrollmentService s = createFixture(2);
            for (String id : List.of("L6", "L7", "L8")) {
                OperationResult res = s.enroll("CS201", id);
                assertEquals(OperationStatus.INELIGIBLE, res.status(), id + " rejected");
                assertEquals(false, res.stateChanged(), id + " no state change");
            }
            assertEquals(0, s.getState().enrolledCount(), "no one enrolled");
            assertEquals(List.of(), s.getState().waitlist(), "no one waitlisted");
            assertInvariants(s);
        });

        runTest("allows enrollment when offering has no prerequisites if learner is ACTIVE", () -> {
            EnrollmentService s = createFixture(1, List.of());
            OperationResult res = s.enroll("CS201", "L5");
            assertEquals(OperationStatus.ENROLLED, res.status(), "L5 enrolled with no prereqs");
            assertInvariants(s);
        });

        // AC 2 & AC 3: Waitlist, Single-Entry Idempotency & FIFO Promotion
        runTest("appends eligible learners to back of FIFO waitlist when course is full", () -> {
            EnrollmentService s = createFixture(2);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");

            OperationResult w1 = s.enroll("CS201", "L3");
            assertEquals(OperationStatus.WAITLISTED, w1.status(), "L3 waitlisted");
            assertEquals(1, w1.waitlistPosition(), "L3 position 1");
            assertEquals(true, w1.stateChanged(), "state changed");

            OperationResult w2 = s.enroll("CS201", "L4");
            assertEquals(OperationStatus.WAITLISTED, w2.status(), "L4 waitlisted");
            assertEquals(2, w2.waitlistPosition(), "L4 position 2");

            assertEquals(List.of("L3", "L4"), s.getState().waitlist(), "FIFO order preserved");
            assertInvariants(s);
        });

        runTest("enforces single-entry idempotency for already enrolled and already waitlisted learners", () -> {
            EnrollmentService s = createFixture(1);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");
            s.enroll("CS201", "L3");
            OfferingState before = s.getState();

            OperationResult dupEnrolled = s.enroll("CS201", "L1");
            assertEquals(OperationStatus.ALREADY_ENROLLED, dupEnrolled.status(), "L1 already enrolled");
            assertEquals(false, dupEnrolled.stateChanged(), "no state change");

            OperationResult dupWait1 = s.enroll("CS201", "L2");
            assertEquals(OperationStatus.ALREADY_WAITLISTED, dupWait1.status(), "L2 already waitlisted");
            assertEquals(1, dupWait1.waitlistPosition(), "L2 position unchanged");
            assertEquals(false, dupWait1.stateChanged(), "no state change");

            OperationResult dupWait2 = s.enroll("CS201", "L3");
            assertEquals(OperationStatus.ALREADY_WAITLISTED, dupWait2.status(), "L3 already waitlisted");
            assertEquals(2, dupWait2.waitlistPosition(), "L3 position unchanged");

            assertEquals(before, s.getState(), "offering state completely unchanged");
            assertInvariants(s);
        });

        runTest("promotes earliest eligible waitlisted learner (FIFO) on enrolled drop", () -> {
            EnrollmentService s = createFixture(2);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");
            s.enroll("CS201", "L3");
            s.enroll("CS201", "L4");

            OperationResult d1 = s.drop("CS201", "L1");
            assertEquals(OperationStatus.DROPPED, d1.status(), "L1 dropped");
            assertEquals("L3", d1.promotedLearnerId(), "L3 promoted first");
            assertEquals(List.of("L2", "L3"), s.getState().enrolled(), "enrolled after d1");
            assertEquals(List.of("L4"), s.getState().waitlist(), "waitlist after d1");

            OperationResult d2 = s.drop("CS201", "L2");
            assertEquals(OperationStatus.DROPPED, d2.status(), "L2 dropped");
            assertEquals("L4", d2.promotedLearnerId(), "L4 promoted second");
            assertEquals(List.of("L3", "L4"), s.getState().enrolled(), "enrolled after d2");
            assertEquals(List.of(), s.getState().waitlist(), "waitlist empty");
            assertInvariants(s);
        });

        runTest("two consecutive drops promote two learners in FIFO order (capacity 15)", () -> {
            EnrollmentService s = CliApp.createSampleService(15);
            for (int i = 1; i <= 15; i++) {
                assertEquals(OperationStatus.ENROLLED, s.enroll("CS201", "L" + i).status(), "L" + i + " enrolled");
            }
            assertEquals(OperationStatus.WAITLISTED, s.enroll("CS201", "L16").status(), "L16 waitlisted #1");
            assertEquals(OperationStatus.WAITLISTED, s.enroll("CS201", "L17").status(), "L17 waitlisted #2");
            assertEquals(OperationStatus.WAITLISTED, s.enroll("CS201", "L18").status(), "L18 waitlisted #3");
            assertEquals(List.of("L16", "L17", "L18"), s.getState().waitlist(), "initial FIFO waitlist");

            // First drop promotes L16
            OperationResult firstDrop = s.drop("CS201", "L1");
            assertEquals(OperationStatus.DROPPED, firstDrop.status(), "L1 dropped");
            assertEquals("L16", firstDrop.promotedLearnerId(), "1st drop promotes L16");
            assertEquals(15, s.getState().enrolledCount(), "capacity stays full after 1st drop");
            assertTrue(s.getState().enrolled().contains("L16"), "L16 is now enrolled");
            assertEquals(List.of("L17", "L18"), s.getState().waitlist(), "waitlist after 1st drop");
            assertInvariants(s);

            // Second consecutive drop promotes L17, leaving L18 at front
            OperationResult secondDrop = s.drop("CS201", "L2");
            assertEquals(OperationStatus.DROPPED, secondDrop.status(), "L2 dropped");
            assertEquals("L17", secondDrop.promotedLearnerId(), "2nd drop promotes L17");
            assertEquals(15, s.getState().enrolledCount(), "capacity stays full after 2nd drop");
            assertTrue(s.getState().enrolled().contains("L17"), "L17 is now enrolled");
            assertEquals(List.of("L18"), s.getState().waitlist(), "L18 remains next in FIFO order");
            assertInvariants(s);
        });

        runTest("removes waitlisted learner on drop without freeing seat or triggering promotion", () -> {
            EnrollmentService s = createFixture(1);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");
            s.enroll("CS201", "L3");

            OperationResult dropW = s.drop("CS201", "L2");
            assertEquals(OperationStatus.DROPPED, dropW.status(), "L2 removed from waitlist");
            assertEquals(null, dropW.promotedLearnerId(), "no promotion");
            assertEquals(List.of("L1"), s.getState().enrolled(), "enrolled unchanged");
            assertEquals(List.of("L3"), s.getState().waitlist(), "waitlist now [L3]");
            assertInvariants(s);
        });

        runTest("allows previously dropped learner to re-enroll and drop again later", () -> {
            EnrollmentService s = createFixture(1);
            s.enroll("CS201", "L1");
            assertEquals(OperationStatus.DROPPED, s.drop("CS201", "L1").status(), "first drop");
            assertEquals(OperationStatus.ENROLLED, s.enroll("CS201", "L1").status(), "re-enroll");
            assertEquals(OperationStatus.DROPPED, s.drop("CS201", "L1").status(), "second drop after re-enroll");
            assertInvariants(s);
        });

        // AC 4: Policy B (Skip and Remove)
        runTest("uses SKIP_AND_REMOVE policy consistently", () -> {
            EnrollmentService s = createFixture(1);
            assertEquals("SKIP_AND_REMOVE", s.getWaitlistPolicy(), "service policy");
            assertEquals("SKIP_AND_REMOVE", s.getState().waitlistPolicy(), "snapshot policy");
        });

        runTest("removes waitlisted learner on hold, records reason, and promotes next eligible learner", () -> {
            EnrollmentService s = createFixture(1);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2"); // #1
            s.enroll("CS201", "L3"); // #2
            s.enroll("CS201", "L4"); // #3

            s.setLearnerStatus("L2", LearnerStatus.HOLD_ADMINISTRATIVE);

            OperationResult d1 = s.drop("CS201", "L1");
            assertEquals("L3", d1.promotedLearnerId(), "removes L2 and promotes L3");
            assertEquals(List.of("L3"), s.getState().enrolled(), "L3 enrolled");
            // L2 was removed; only L4 remains on waitlist
            assertEquals(List.of("L4"), s.getState().waitlist(), "L2 removed, L4 remains on waitlist");

            // Reason recorded both in OperationResult and OfferingState
            assertEquals(1, d1.removedIneligibleWaitlisted().size(), "1 ineligible removal in result");
            WaitlistRemovalRecord rec = d1.removedIneligibleWaitlisted().get(0);
            assertEquals("L2", rec.learnerId(), "removed learner is L2");
            assertTrue(rec.reason().contains("HOLD_ADMINISTRATIVE"), "reason records HOLD_ADMINISTRATIVE");
            assertEquals(List.of(rec), s.getState().waitlistRemovals(), "removal persisted in offering state");

            // Restoring L2 does NOT restore their old FIFO spot; dropping L3 promotes L4
            s.setLearnerStatus("L2", LearnerStatus.ACTIVE);
            OperationResult d2 = s.drop("CS201", "L3");
            assertEquals("L4", d2.promotedLearnerId(), "L4 promoted because L2 was removed");
            assertEquals(List.of("L4"), s.getState().enrolled(), "L4 enrolled");
            assertEquals(List.of(), s.getState().waitlist(), "waitlist empty");

            // L2 can re-enroll (waitlisted at back since course is full)
            OperationResult reJoin = s.enroll("CS201", "L2");
            assertEquals(OperationStatus.WAITLISTED, reJoin.status(), "L2 can rejoin waitlist after regaining eligibility");
            assertEquals(1, reJoin.waitlistPosition(), "L2 is at position 1");
            assertInvariants(s);
        });

        runTest("removes waitlisted learner whose prerequisite credit was revoked and records reason", () -> {
            EnrollmentService s = createFixture(1);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");
            s.enroll("CS201", "L3");

            s.revokeCompletedCourse("L2", "MATH101");

            OperationResult d1 = s.drop("CS201", "L1");
            assertEquals("L3", d1.promotedLearnerId(), "L3 promoted while ineligible L2 removed");
            assertEquals(List.of(), s.getState().waitlist(), "waitlist is now empty");
            assertEquals(1, d1.removedIneligibleWaitlisted().size(), "1 removal recorded");
            assertEquals("L2", d1.removedIneligibleWaitlisted().get(0).learnerId(), "removed learner is L2");
            assertTrue(d1.removedIneligibleWaitlisted().get(0).reason().contains("MATH101"), "reason mentions MATH101");

            // Dropping removed learner L2 returns NOT_FOUND (was removed for ineligibility, not dropped)
            OperationResult dropRemoved = s.drop("CS201", "L2");
            assertEquals(OperationStatus.NOT_FOUND, dropRemoved.status(), "removed learner is NOT_FOUND on drop");
            assertInvariants(s);
        });

        runTest("removes all ineligible waitlisted learners with reasons and leaves seat open when none eligible", () -> {
            EnrollmentService s = createFixture(1);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");
            s.enroll("CS201", "L3");

            s.setLearnerStatus("L2", LearnerStatus.HOLD_ACADEMIC);
            s.revokeCompletedCourse("L3", "CS101");

            OperationResult d = s.drop("CS201", "L1");
            assertEquals(OperationStatus.DROPPED, d.status(), "L1 dropped");
            assertEquals(null, d.promotedLearnerId(), "no one promoted");
            assertEquals(0, s.getState().enrolledCount(), "enrolledCount decremented");
            assertEquals(1, s.getState().availableSeats(), "seat stays open");
            assertEquals(List.of(), s.getState().waitlist(), "all ineligible learners removed from waitlist");
            assertEquals(2, d.removedIneligibleWaitlisted().size(), "both removals recorded");
            assertEquals("L2", d.removedIneligibleWaitlisted().get(0).learnerId(), "L2 recorded first");
            assertTrue(d.removedIneligibleWaitlisted().get(0).reason().contains("HOLD_ACADEMIC"), "L2 reason recorded");
            assertEquals("L3", d.removedIneligibleWaitlisted().get(1).learnerId(), "L3 recorded second");
            assertTrue(d.removedIneligibleWaitlisted().get(1).reason().contains("CS101"), "L3 reason recorded");
            assertEquals(2, s.getState().waitlistRemovals().size(), "both removals stored on offering state");
            assertInvariants(s);
        });

        // AC 5: Invalid Requests & State Integrity
        runTest("rejects unknown or blank course/learner IDs with zero state impact", () -> {
            EnrollmentService s = createFixture(2);
            s.enroll("CS201", "L1");
            OfferingState before = s.getState();

            List<OperationResult> results = List.of(
                    s.enroll("UNKNOWN", "L2"),
                    s.enroll("CS201", "UNKNOWN"),
                    s.enroll("CS201", ""),
                    s.enroll("CS201", "   "),
                    s.enroll("CS201", null),
                    s.enroll("", "L2"),
                    s.enroll(null, "L2"),
                    s.drop("UNKNOWN", "L1"),
                    s.drop("CS201", "UNKNOWN"),
                    s.drop("CS201", ""),
                    s.drop("CS201", "   "),
                    s.drop("CS201", null),
                    s.drop("", "L1")
            );

            for (OperationResult res : results) {
                assertEquals(OperationStatus.INVALID_REQUEST, res.status(), "invalid request rejected");
                assertEquals(false, res.stateChanged(), "no state change");
                assertEquals(null, res.promotedLearnerId(), "no promotion");
            }
            assertEquals(before, s.getState(), "state completely untouched");
            assertInvariants(s);
        });

        runTest("rejects dropping a learner who is not enrolled or waitlisted with NOT_FOUND", () -> {
            EnrollmentService s = createFixture(1);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");
            OfferingState before = s.getState();

            OperationResult res = s.drop("CS201", "L3");
            assertEquals(OperationStatus.NOT_FOUND, res.status(), "L3 not found");
            assertEquals(false, res.stateChanged(), "state untouched");
            assertEquals(before, s.getState(), "exact state preserved");
            assertInvariants(s);
        });

        runTest("rejects duplicate drop with ALREADY_DROPPED without freeing a second seat or double-promoting", () -> {
            EnrollmentService s = createFixture(2);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");
            s.enroll("CS201", "L3");
            s.enroll("CS201", "L4");

            OperationResult firstDrop = s.drop("CS201", "L1");
            assertEquals("L3", firstDrop.promotedLearnerId(), "L3 promoted on first drop");
            OfferingState afterFirstDrop = s.getState();

            OperationResult dupDrop = s.drop("CS201", "L1");
            assertEquals(OperationStatus.ALREADY_DROPPED, dupDrop.status(), "duplicate drop rejected");
            assertEquals(false, dupDrop.stateChanged(), "no state change");
            assertEquals(null, dupDrop.promotedLearnerId(), "no second promotion");
            assertEquals(afterFirstDrop, s.getState(), "state untouched");

            // Duplicate drop of a previously waitlisted learner
            assertEquals(OperationStatus.DROPPED, s.drop("CS201", "L4").status(), "waitlisted L4 dropped");
            OfferingState afterWaitlistDrop = s.getState();
            OperationResult dupWaitlistDrop = s.drop("CS201", "L4");
            assertEquals(OperationStatus.ALREADY_DROPPED, dupWaitlistDrop.status(), "duplicate waitlist drop rejected");
            assertEquals(afterWaitlistDrop, s.getState(), "state untouched");
            assertInvariants(s);
        });

        runTest("decrements enrolledCount and keeps seat open when dropping with empty waitlist", () -> {
            EnrollmentService s = createFixture(2);
            s.enroll("CS201", "L1");
            s.enroll("CS201", "L2");

            OperationResult d = s.drop("CS201", "L1");
            assertEquals(OperationStatus.DROPPED, d.status(), "L1 dropped");
            assertEquals(null, d.promotedLearnerId(), "no promotion");
            assertEquals(1, s.getState().enrolledCount(), "enrolledCount is 1");
            assertEquals(1, s.getState().availableSeats(), "1 seat open");
            assertEquals(List.of("L2"), s.getState().enrolled(), "only L2 enrolled");
            assertInvariants(s);
        });

        // Concurrency: Thread-safety under racing enroll and drop calls
        runTest("concurrent enrolls and duplicate enrolls preserve capacity and single-entry guarantee", () -> {
            CourseOffering offering = new CourseOffering("CS201", "Data Structures", 15, List.of("CS101", "MATH101"));
            List<Learner> learners = new ArrayList<>();
            for (int i = 1; i <= 25; i++) {
                learners.add(new Learner("L" + i, "Learner " + i, LearnerStatus.ACTIVE, List.of("CS101", "MATH101")));
            }
            EnrollmentService s = new EnrollmentService(offering, learners);

            List<String> requests = new ArrayList<>();
            for (int i = 1; i <= 25; i++) {
                requests.add("L" + i);
            }
            // Add 5 duplicate concurrent enroll requests for L1
            for (int i = 0; i < 5; i++) {
                requests.add("L1");
            }

            ExecutorService pool = Executors.newFixedThreadPool(requests.size());
            CountDownLatch ready = new CountDownLatch(requests.size());
            CountDownLatch start = new CountDownLatch(1);
            try {
                List<Future<OperationResult>> futures = new ArrayList<>();
                for (String learnerId : requests) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        return s.enroll("CS201", learnerId);
                    }));
                }
                ready.await();
                start.countDown();

                int enrolledOps = 0;
                int waitlistedOps = 0;
                int duplicateOps = 0;
                for (Future<OperationResult> f : futures) {
                    OperationResult res = f.get();
                    if (res.status() == OperationStatus.ENROLLED) {
                        enrolledOps++;
                    } else if (res.status() == OperationStatus.WAITLISTED) {
                        waitlistedOps++;
                    } else if (res.status() == OperationStatus.ALREADY_ENROLLED
                            || res.status() == OperationStatus.ALREADY_WAITLISTED) {
                        duplicateOps++;
                    } else {
                        throw new AssertionError("Unexpected status: " + res.status());
                    }
                }

                assertEquals(15, enrolledOps, "exactly 15 ENROLLED results");
                assertEquals(10, waitlistedOps, "exactly 10 WAITLISTED results");
                assertEquals(5, duplicateOps, "exactly 5 idempotent duplicate results");
                assertEquals(15, s.getState().enrolledCount(), "enrolledCount == 15");
                assertEquals(10, s.getState().waitlist().size(), "waitlist size == 10");
                assertInvariants(s);
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                pool.shutdownNow();
            }
        });

        runTest("concurrent drops and duplicate drops promote each waitlisted learner once without double-promotion", () -> {
            CourseOffering offering = new CourseOffering("CS201", "Data Structures", 15, List.of("CS101", "MATH101"));
            List<Learner> learners = new ArrayList<>();
            for (int i = 1; i <= 25; i++) {
                learners.add(new Learner("L" + i, "Learner " + i, LearnerStatus.ACTIVE, List.of("CS101", "MATH101")));
            }
            EnrollmentService s = new EnrollmentService(offering, learners);

            for (int i = 1; i <= 25; i++) {
                s.enroll("CS201", "L" + i);
            }
            assertEquals(15, s.getState().enrolledCount(), "initially full");
            assertEquals(10, s.getState().waitlist().size(), "initially 10 waitlisted");

            // 10 distinct drops (L1..L10) + 5 duplicate concurrent drops for L1
            List<String> dropRequests = new ArrayList<>();
            for (int i = 1; i <= 10; i++) {
                dropRequests.add("L" + i);
            }
            for (int i = 0; i < 5; i++) {
                dropRequests.add("L1");
            }

            ExecutorService pool = Executors.newFixedThreadPool(dropRequests.size());
            CountDownLatch ready = new CountDownLatch(dropRequests.size());
            CountDownLatch start = new CountDownLatch(1);
            try {
                List<Future<OperationResult>> futures = new ArrayList<>();
                for (String learnerId : dropRequests) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        return s.drop("CS201", learnerId);
                    }));
                }
                ready.await();
                start.countDown();

                int droppedOps = 0;
                int alreadyDroppedOps = 0;
                Set<String> promotedIds = new HashSet<>();
                for (Future<OperationResult> f : futures) {
                    OperationResult res = f.get();
                    if (res.status() == OperationStatus.DROPPED) {
                        droppedOps++;
                        assertTrue(res.promotedLearnerId() != null, "every enrolled drop promotes a learner");
                        assertTrue(promotedIds.add(res.promotedLearnerId()), "no waitlisted learner promoted twice");
                    } else if (res.status() == OperationStatus.ALREADY_DROPPED) {
                        alreadyDroppedOps++;
                        assertEquals(null, res.promotedLearnerId(), "duplicate drop triggers no promotion");
                    } else {
                        throw new AssertionError("Unexpected status: " + res.status());
                    }
                }

                assertEquals(10, droppedOps, "exactly 10 DROPPED results");
                assertEquals(5, alreadyDroppedOps, "exactly 5 ALREADY_DROPPED results");
                assertEquals(10, promotedIds.size(), "all 10 waitlisted learners promoted uniquely");
                assertEquals(15, s.getState().enrolledCount(), "capacity remains full at 15");
                assertEquals(List.of(), s.getState().waitlist(), "waitlist drained cleanly");
                assertInvariants(s);
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                pool.shutdownNow();
            }
        });

        System.out.println();
        System.out.println("Summary: " + passed + " passed, " + failed + " failed.");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
