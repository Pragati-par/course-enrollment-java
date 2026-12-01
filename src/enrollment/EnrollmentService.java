package enrollment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe, in-memory enrollment, dropping, and FIFO waitlist promotion service
 * for a single course offering.
 *
 * <p>Concurrency Guarantee:
 * All state reads and mutations are serialized through a private fair
 * {@link ReentrantLock}, ensuring capacity bounds, single-entry idempotency,
 * strict FIFO waitlist ordering, and atomic drop-and-promotion scans under
 * concurrent access.
 *
 * <p>Stated Policy for Ineligible Waitlisted Learners:
 * Policy B — Skip and Remove ({@value CourseOffering#WAITLIST_POLICY}).
 * During a drop-triggered promotion scan, waitlisted learners who are
 * currently ineligible (non-ACTIVE status or missing required prerequisites)
 * are removed from the waitlist with the reason recorded, and the scan
 * continues to promote the earliest eligible learner behind them.
 */
public final class EnrollmentService {
    private final CourseOffering offering;
    private final Map<String, Learner> learners;
    private final ReentrantLock lock = new ReentrantLock(true);

    public EnrollmentService(CourseOffering offering, Collection<Learner> initialLearners) {
        this.offering = Objects.requireNonNull(offering, "CourseOffering must not be null.");
        this.learners = new LinkedHashMap<>();
        if (initialLearners != null) {
            for (Learner learner : initialLearners) {
                addLearner(learner);
            }
        }
    }

    public void addLearner(Learner learner) {
        Objects.requireNonNull(learner, "Learner must not be null.");
        lock.lock();
        try {
            if (learners.containsKey(learner.getId())) {
                throw new IllegalArgumentException("Learner '" + learner.getId() + "' already exists.");
            }
            learners.put(learner.getId(), learner);
        } finally {
            lock.unlock();
        }
    }

    public void setLearnerStatus(String learnerId, LearnerStatus status) {
        lock.lock();
        try {
            Learner learner = requireRegisteredLearner(learnerId);
            learner.setStatus(status);
        } finally {
            lock.unlock();
        }
    }

    public void grantCompletedCourse(String learnerId, String completedCourseId) {
        lock.lock();
        try {
            Learner learner = requireRegisteredLearner(learnerId);
            learner.grantCompletedCourse(completedCourseId);
        } finally {
            lock.unlock();
        }
    }

    public void revokeCompletedCourse(String learnerId, String completedCourseId) {
        lock.lock();
        try {
            Learner learner = requireRegisteredLearner(learnerId);
            learner.revokeCompletedCourse(completedCourseId);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Evaluates whether a learner satisfies all eligibility requirements:
     * 1. Learner has ACTIVE status.
     * 2. Learner's completed courses contain all required prerequisites.
     */
    public EligibilityCheck checkEligibility(Learner learner) {
        Objects.requireNonNull(learner, "Learner must not be null.");
        lock.lock();
        try {
            List<String> reasons = new ArrayList<>();

            if (learner.getStatus() != LearnerStatus.ACTIVE) {
                reasons.add("learner status is " + learner.getStatus() + " (must be ACTIVE)");
            }

            List<String> missingPrereqs = new ArrayList<>();
            for (String prereq : offering.getRequiredPrerequisites()) {
                if (!learner.getCompletedCourses().contains(prereq)) {
                    missingPrereqs.add(prereq);
                }
            }
            if (!missingPrereqs.isEmpty()) {
                reasons.add("missing required prerequisites: " + String.join(", ", missingPrereqs));
            }

            return new EligibilityCheck(reasons.isEmpty(), reasons);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Enrolls an eligible learner in the offering, or appends them to the FIFO
     * waitlist if the offering is at capacity.
     */
    public OperationResult enroll(String courseId, String learnerId) {
        lock.lock();
        try {
            OperationResult validationError = validateRequest(courseId, learnerId);
            if (validationError != null) {
                return validationError;
            }

            String cid = courseId.trim();
            String lid = learnerId.trim();
            Learner learner = learners.get(lid);

            // Single-entry guarantee (Idempotency)
            if (offering.enrolledMutable().contains(lid)) {
                return new OperationResult(
                        OperationStatus.ALREADY_ENROLLED,
                        "Learner '" + lid + "' is already enrolled in '" + cid + "'.",
                        cid, lid, null, null, false
                );
            }

            int existingWaitlistIndex = offering.waitlistMutable().indexOf(lid);
            if (existingWaitlistIndex != -1) {
                int pos = existingWaitlistIndex + 1;
                return new OperationResult(
                        OperationStatus.ALREADY_WAITLISTED,
                        "Learner '" + lid + "' is already on the waitlist for '" + cid + "' at position " + pos + ".",
                        cid, lid, null, pos, false
                );
            }

            // Eligibility check
            EligibilityCheck eligibility = checkEligibility(learner);
            if (!eligibility.eligible()) {
                return new OperationResult(
                        OperationStatus.INELIGIBLE,
                        "Learner '" + lid + "' is ineligible for '" + cid + "': " + String.join("; ", eligibility.reasons()) + ".",
                        cid, lid, null, null, false
                );
            }

            // Capacity check
            if (offering.getEnrolledCount() < offering.getCapacity()) {
                offering.enrolledMutable().add(lid);
                offering.droppedMutable().remove(lid);
                return new OperationResult(
                        OperationStatus.ENROLLED,
                        "Learner '" + lid + "' enrolled in '" + cid + "' (" + offering.getEnrolledCount() + "/" + offering.getCapacity() + ").",
                        cid, lid, null, null, true
                );
            }

            offering.waitlistMutable().add(lid);
            offering.droppedMutable().remove(lid);
            int pos = offering.waitlistMutable().size();
            return new OperationResult(
                    OperationStatus.WAITLISTED,
                    "Course '" + cid + "' is full (" + offering.getEnrolledCount() + "/" + offering.getCapacity() + "); learner '" + lid + "' added to waitlist at position " + pos + ".",
                    cid, lid, null, pos, true
            );
        } finally {
            lock.unlock();
        }
    }

    /**
     * Drops a learner from either the enrolled set or the waitlist.
     * Dropping an enrolled learner immediately scans the waitlist FIFO using
     * Policy B (Skip and Remove): ineligible waitlisted learners are removed
     * with their reason recorded, and the earliest eligible learner is promoted.
     */
    public OperationResult drop(String courseId, String learnerId) {
        lock.lock();
        try {
            OperationResult validationError = validateRequest(courseId, learnerId);
            if (validationError != null) {
                return validationError;
            }

            String cid = courseId.trim();
            String lid = learnerId.trim();

            // Case 1: Enrolled learner drops -> free seat and attempt FIFO promotion
            if (offering.enrolledMutable().remove(lid)) {
                offering.droppedMutable().add(lid);
                List<WaitlistRemovalRecord> removedDuringScan = new ArrayList<>();
                String promotedId = promoteNextEligibleWaitlistedLearner(removedDuringScan);

                StringBuilder msg = new StringBuilder("Learner '").append(lid).append("' dropped from '").append(cid).append("'");
                if (!removedDuringScan.isEmpty()) {
                    msg.append("; removed ineligible waitlisted learner(s): ").append(removedDuringScan);
                }
                if (promotedId != null) {
                    msg.append("; promoted waitlisted learner '").append(promotedId).append("'.");
                } else {
                    msg.append("; seat remains open (").append(offering.getEnrolledCount()).append("/").append(offering.getCapacity()).append(").");
                }

                return new OperationResult(
                        OperationStatus.DROPPED,
                        msg.toString(),
                        cid, lid, promotedId, null, true, removedDuringScan
                );
            }

            // Case 2: Waitlisted learner drops -> remove from queue only (no promotion)
            int waitlistIndex = offering.waitlistMutable().indexOf(lid);
            if (waitlistIndex != -1) {
                offering.waitlistMutable().remove(waitlistIndex);
                offering.droppedMutable().add(lid);

                return new OperationResult(
                        OperationStatus.DROPPED,
                        "Learner '" + lid + "' removed from waitlist for '" + cid + "' (no seat freed).",
                        cid, lid, null, null, true
                );
            }

            // Case 3: Duplicate drop request
            if (offering.droppedMutable().contains(lid)) {
                return new OperationResult(
                        OperationStatus.ALREADY_DROPPED,
                        "Learner '" + lid + "' was already dropped from '" + cid + "'.",
                        cid, lid, null, null, false
                );
            }

            // Case 4: Learner is neither enrolled nor waitlisted
            return new OperationResult(
                    OperationStatus.NOT_FOUND,
                    "Learner '" + lid + "' is not enrolled or waitlisted in '" + cid + "'.",
                    cid, lid, null, null, false
            );
        } finally {
            lock.unlock();
        }
    }

    /**
     * Policy B (Skip and Remove): scans the waitlist front to back, removing
     * ineligible waitlisted learners and recording the reason for each removal,
     * until either an eligible learner is promoted or the waitlist is exhausted.
     * Caller must hold {@link #lock}.
     */
    private String promoteNextEligibleWaitlistedLearner(List<WaitlistRemovalRecord> removedDuringScan) {
        if (offering.getEnrolledCount() >= offering.getCapacity()) {
            return null;
        }

        List<String> waitlist = offering.waitlistMutable();
        while (!waitlist.isEmpty()) {
            String candidateId = waitlist.remove(0);
            Learner candidate = learners.get(candidateId);
            if (candidate == null) {
                WaitlistRemovalRecord record = new WaitlistRemovalRecord(candidateId, "learner record no longer exists");
                offering.waitlistRemovalsMutable().add(record);
                removedDuringScan.add(record);
                continue;
            }

            EligibilityCheck eligibility = checkEligibility(candidate);
            if (eligibility.eligible()) {
                offering.enrolledMutable().add(candidateId);
                offering.droppedMutable().remove(candidateId);
                return candidateId;
            }

            // Policy B: remove ineligible learner and record the reason
            WaitlistRemovalRecord record = new WaitlistRemovalRecord(
                    candidateId,
                    String.join("; ", eligibility.reasons())
            );
            offering.waitlistRemovalsMutable().add(record);
            removedDuringScan.add(record);
        }

        return null;
    }

    private OperationResult validateRequest(String courseId, String learnerId) {
        if (isBlank(courseId)) {
            return new OperationResult(
                    OperationStatus.INVALID_REQUEST,
                    "Course ID is required and cannot be blank.",
                    courseId,
                    isBlank(learnerId) ? null : learnerId.trim(),
                    null, null, false
            );
        }

        String cid = courseId.trim();
        if (!cid.equals(offering.getCourseId())) {
            return new OperationResult(
                    OperationStatus.INVALID_REQUEST,
                    "Unknown course ID '" + cid + "'.",
                    cid,
                    isBlank(learnerId) ? null : learnerId.trim(),
                    null, null, false
            );
        }

        if (isBlank(learnerId)) {
            return new OperationResult(
                    OperationStatus.INVALID_REQUEST,
                    "Learner ID is required and cannot be blank.",
                    cid, null, null, null, false
            );
        }

        String lid = learnerId.trim();
        if (!learners.containsKey(lid)) {
            return new OperationResult(
                    OperationStatus.INVALID_REQUEST,
                    "Unknown learner ID '" + lid + "'.",
                    cid, lid, null, null, false
            );
        }

        return null;
    }

    private Learner requireRegisteredLearner(String learnerId) {
        if (isBlank(learnerId)) {
            throw new IllegalArgumentException("Learner id must be a non-empty string.");
        }
        Learner learner = learners.get(learnerId.trim());
        if (learner == null) {
            throw new IllegalArgumentException("Unknown learner '" + learnerId + "'.");
        }
        return learner;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    public OfferingState getState() {
        lock.lock();
        try {
            return offering.toSnapshot();
        } finally {
            lock.unlock();
        }
    }

    public Collection<Learner> getLearners() {
        lock.lock();
        try {
            return List.copyOf(learners.values());
        } finally {
            lock.unlock();
        }
    }

    public String getWaitlistPolicy() {
        return CourseOffering.WAITLIST_POLICY;
    }
}
