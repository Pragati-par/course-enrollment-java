package enrollment;

/**
 * Account standing for a learner. Only ACTIVE learners are eligible to enroll
 * or be promoted from the waitlist.
 */
public enum LearnerStatus {
    ACTIVE,
    HOLD_ACADEMIC,
    HOLD_ADMINISTRATIVE,
    INACTIVE
}
