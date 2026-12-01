package enrollment;

import java.util.List;

/**
 * Result of checking a learner's eligibility against a course offering.
 */
public record EligibilityCheck(boolean eligible, List<String> reasons) {
    public EligibilityCheck {
        reasons = List.copyOf(reasons);
    }
}
