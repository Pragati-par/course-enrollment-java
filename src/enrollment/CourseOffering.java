package enrollment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Represents a single course offering with bounded capacity and a FIFO waitlist.
 */
public final class CourseOffering {
    public static final String WAITLIST_POLICY = "SKIP_AND_REMOVE";

    private final String courseId;
    private final String title;
    private final int capacity;
    private final Set<String> requiredPrerequisites;
    private final Set<String> enrolled;
    private final List<String> waitlist;
    private final Set<String> dropped;
    private final List<WaitlistRemovalRecord> waitlistRemovals;

    public CourseOffering(String courseId, String title, int capacity, Collection<String> requiredPrerequisites) {
        if (courseId == null || courseId.trim().isEmpty()) {
            throw new IllegalArgumentException("Course offering courseId must be a non-empty string.");
        }
        if (capacity < 1) {
            throw new IllegalArgumentException("Course offering capacity must be an integer >= 1.");
        }

        this.courseId = courseId.trim();
        this.title = (title == null || title.trim().isEmpty()) ? this.courseId : title.trim();
        this.capacity = capacity;
        this.requiredPrerequisites = new LinkedHashSet<>();

        if (requiredPrerequisites != null) {
            for (String prereq : requiredPrerequisites) {
                if (prereq == null || prereq.trim().isEmpty()) {
                    throw new IllegalArgumentException("Prerequisite course IDs must be non-empty strings.");
                }
                this.requiredPrerequisites.add(prereq.trim());
            }
        }

        this.enrolled = new LinkedHashSet<>();
        this.waitlist = new ArrayList<>();
        this.dropped = new HashSet<>();
        this.waitlistRemovals = new ArrayList<>();
    }

    public String getCourseId() {
        return courseId;
    }

    public String getTitle() {
        return title;
    }

    public int getCapacity() {
        return capacity;
    }

    public int getEnrolledCount() {
        return enrolled.size();
    }

    public int getAvailableSeats() {
        return capacity - enrolled.size();
    }

    public Set<String> getRequiredPrerequisites() {
        return Collections.unmodifiableSet(requiredPrerequisites);
    }

    Set<String> enrolledMutable() {
        return enrolled;
    }

    List<String> waitlistMutable() {
        return waitlist;
    }

    Set<String> droppedMutable() {
        return dropped;
    }

    List<WaitlistRemovalRecord> waitlistRemovalsMutable() {
        return waitlistRemovals;
    }

    public OfferingState toSnapshot() {
        return new OfferingState(
                courseId,
                title,
                capacity,
                getEnrolledCount(),
                getAvailableSeats(),
                List.copyOf(requiredPrerequisites),
                List.copyOf(enrolled),
                List.copyOf(waitlist),
                WAITLIST_POLICY,
                List.copyOf(waitlistRemovals)
        );
    }
}
