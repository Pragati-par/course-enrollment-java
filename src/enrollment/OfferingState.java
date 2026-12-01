package enrollment;

import java.util.List;

/**
 * Immutable snapshot of the course offering state.
 */
public record OfferingState(
        String courseId,
        String title,
        int capacity,
        int enrolledCount,
        int availableSeats,
        List<String> requiredPrerequisites,
        List<String> enrolled,
        List<String> waitlist,
        String waitlistPolicy,
        List<WaitlistRemovalRecord> waitlistRemovals
) {
    public OfferingState {
        requiredPrerequisites = List.copyOf(requiredPrerequisites);
        enrolled = List.copyOf(enrolled);
        waitlist = List.copyOf(waitlist);
        waitlistRemovals = List.copyOf(waitlistRemovals);
    }
}
