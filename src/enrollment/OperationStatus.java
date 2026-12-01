package enrollment;

/**
 * Outcome codes returned by enrollment and drop operations.
 */
public enum OperationStatus {
    ENROLLED,
    WAITLISTED,
    ALREADY_ENROLLED,
    ALREADY_WAITLISTED,
    INELIGIBLE,
    DROPPED,
    NOT_FOUND,
    ALREADY_DROPPED,
    INVALID_REQUEST
}
