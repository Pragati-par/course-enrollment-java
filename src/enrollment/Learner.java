package enrollment;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Represents a learner in the in-memory store.
 */
public final class Learner {
    private final String id;
    private final String name;
    private LearnerStatus status;
    private final Set<String> completedCourses;

    public Learner(String id, String name, LearnerStatus status, Collection<String> completedCourses) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Learner id must be a non-empty string.");
        }
        Objects.requireNonNull(status, "Learner status must not be null.");

        this.id = id.trim();
        this.name = (name == null || name.trim().isEmpty()) ? this.id : name.trim();
        this.status = status;
        this.completedCourses = new LinkedHashSet<>();

        if (completedCourses != null) {
            for (String courseId : completedCourses) {
                if (courseId == null || courseId.trim().isEmpty()) {
                    throw new IllegalArgumentException("Completed course IDs must be non-empty strings.");
                }
                this.completedCourses.add(courseId.trim());
            }
        }
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public LearnerStatus getStatus() {
        return status;
    }

    void setStatus(LearnerStatus status) {
        this.status = Objects.requireNonNull(status, "Learner status must not be null.");
    }

    public Set<String> getCompletedCourses() {
        return Collections.unmodifiableSet(completedCourses);
    }

    void grantCompletedCourse(String courseId) {
        if (courseId == null || courseId.trim().isEmpty()) {
            throw new IllegalArgumentException("Completed course id must be non-empty.");
        }
        completedCourses.add(courseId.trim());
    }

    void revokeCompletedCourse(String courseId) {
        if (courseId == null || courseId.trim().isEmpty()) {
            throw new IllegalArgumentException("Completed course id must be non-empty.");
        }
        completedCourses.remove(courseId.trim());
    }
}
