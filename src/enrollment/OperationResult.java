package enrollment;

import java.util.List;

/**
 * Immutable structured result returned by every enroll/drop operation.
 */
public record OperationResult(
        OperationStatus status,
        String message,
        String courseId,
        String learnerId,
        String promotedLearnerId,
        Integer waitlistPosition,
        boolean stateChanged,
        List<WaitlistRemovalRecord> removedIneligibleWaitlisted
) {
    public OperationResult {
        removedIneligibleWaitlisted = (removedIneligibleWaitlisted == null)
                ? List.of()
                : List.copyOf(removedIneligibleWaitlisted);
    }

    public OperationResult(
            OperationStatus status,
            String message,
            String courseId,
            String learnerId,
            String promotedLearnerId,
            Integer waitlistPosition,
            boolean stateChanged
    ) {
        this(status, message, courseId, learnerId, promotedLearnerId, waitlistPosition, stateChanged, List.of());
    }

    @Override
    public String toString() {
        return String.format(
                "OperationResult{status=%s, stateChanged=%s, courseId=%s, learnerId=%s, promotedLearnerId=%s, waitlistPosition=%s, removedIneligibleWaitlisted=%s, message='%s'}",
                status, stateChanged, courseId, learnerId, promotedLearnerId, waitlistPosition, removedIneligibleWaitlisted, message
        );
    }
}
