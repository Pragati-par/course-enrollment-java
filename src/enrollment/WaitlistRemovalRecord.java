package enrollment;

import java.util.Objects;

/**
 * Audit record created when an ineligible learner is removed from the waitlist
 * during a promotion scan under Policy B (Skip and Remove).
 */
public record WaitlistRemovalRecord(String learnerId, String reason) {
    public WaitlistRemovalRecord {
        Objects.requireNonNull(learnerId, "learnerId must not be null.");
        Objects.requireNonNull(reason, "reason must not be null.");
    }

    @Override
    public String toString() {
        return learnerId + " (" + reason + ")";
    }
}
