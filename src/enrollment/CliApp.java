package enrollment;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Command-line prototype for single-offering course enrollment and FIFO waitlist promotion.
 *
 * Usage:
 *   java -cp out enrollment.CliApp demo
 *   java -cp out enrollment.CliApp [--capacity <n>]
 */
public final class CliApp {
    public static final int DEFAULT_CAPACITY = 15;

    /**
     * Builds a pre-populated in-memory EnrollmentService with enough sample learners
     * to fill the given capacity, exercise FIFO waitlisting, and test ineligible cases.
     *
     * At default capacity = 15:
     *   - L1..L18: ACTIVE with prerequisites [CS101, MATH101]
     *   - L19:     ACTIVE missing MATH101 (only [CS101])
     *   - L20:     HOLD_ACADEMIC with prerequisites [CS101, MATH101]
     */
    public static EnrollmentService createSampleService(int capacity) {
        CourseOffering offering = new CourseOffering(
                "CS201",
                "Data Structures & Algorithms",
                capacity,
                List.of("CS101", "MATH101")
        );

        int eligibleCount = Math.max(capacity + 3, 18);
        List<Learner> learners = new ArrayList<>(eligibleCount + 2);
        for (int i = 1; i <= eligibleCount; i++) {
            learners.add(new Learner(
                    "L" + i,
                    "Learner " + i,
                    LearnerStatus.ACTIVE,
                    List.of("CS101", "MATH101")
            ));
        }

        // Ineligible sample learners (missing prerequisite & academic hold)
        int missingPrereqIndex = eligibleCount + 1;
        int holdIndex = eligibleCount + 2;
        learners.add(new Learner(
                "L" + missingPrereqIndex,
                "Learner " + missingPrereqIndex + " (Missing MATH101)",
                LearnerStatus.ACTIVE,
                List.of("CS101")
        ));
        learners.add(new Learner(
                "L" + holdIndex,
                "Learner " + holdIndex + " (Academic Hold)",
                LearnerStatus.HOLD_ACADEMIC,
                List.of("CS101", "MATH101")
        ));

        return new EnrollmentService(offering, learners);
    }

    private static String formatState(EnrollmentService service) {
        OfferingState s = service.getState();
        String prereqs = s.requiredPrerequisites().isEmpty()
                ? "none"
                : String.join(", ", s.requiredPrerequisites());
        return String.join(System.lineSeparator(),
                "Course: " + s.courseId() + " (" + s.title() + ")",
                "Prerequisites: " + prereqs,
                "Capacity: " + s.enrolledCount() + "/" + s.capacity() + " (open seats: " + s.availableSeats() + ")",
                "Enrolled: " + s.enrolled(),
                "Waitlist (FIFO, policy=" + s.waitlistPolicy() + "): " + s.waitlist(),
                "Recorded Ineligible Removals: " + s.waitlistRemovals()
        );
    }

    private static void logOp(String label, OperationResult result) {
        System.out.println();
        System.out.println("> " + label);
        System.out.println("  status=" + result.status()
                + " stateChanged=" + result.stateChanged()
                + " promoted=" + (result.promotedLearnerId() != null ? result.promotedLearnerId() : "none"));
        System.out.println("  message: " + result.message());
    }

    private static void runDemo(int capacity) {
        EnrollmentService service = createSampleService(capacity);
        String cid = service.getState().courseId();

        int eligibleCount = Math.max(capacity + 3, 18);
        String firstWaitlisted = "L" + (capacity + 1);
        String secondWaitlisted = "L" + (capacity + 2);
        String missingPrereqId = "L" + (eligibleCount + 1);
        String holdLearnerId = "L" + (eligibleCount + 2);

        System.out.println("=== Single-Offering Enrollment & FIFO Waitlist Demo (Java, capacity=" + capacity + ") ===");
        System.out.println();
        System.out.println(formatState(service));

        // Fill seats 1..(capacity - 1), then log the final seat fill
        if (capacity > 1) {
            for (int i = 1; i < capacity; i++) {
                service.enroll(cid, "L" + i);
            }
            System.out.println();
            String range = (capacity == 2) ? "L1" : ("L1..L" + (capacity - 1));
            System.out.println("> Enrolled " + range + " into open seats.");
        }
        logOp("enroll L" + capacity + " (fills final seat " + capacity + "/" + capacity + ")",
                service.enroll(cid, "L" + capacity));

        logOp("enroll L1 again (idempotent)", service.enroll(cid, "L1"));
        logOp("enroll " + missingPrereqId + " (missing MATH101 prerequisite)", service.enroll(cid, missingPrereqId));
        logOp("enroll " + holdLearnerId + " (academic hold)", service.enroll(cid, holdLearnerId));
        logOp("enroll " + firstWaitlisted + " (full -> waitlisted #1)", service.enroll(cid, firstWaitlisted));
        logOp("enroll " + secondWaitlisted + " (full -> waitlisted #2)", service.enroll(cid, secondWaitlisted));
        logOp("enroll " + firstWaitlisted + " again (idempotent waitlist)", service.enroll(cid, firstWaitlisted));

        System.out.println();
        System.out.println("> Place " + firstWaitlisted + " on HOLD_ADMINISTRATIVE while waitlisted (Policy B: Skip and Remove)");
        service.setLearnerStatus(firstWaitlisted, LearnerStatus.HOLD_ADMINISTRATIVE);

        logOp("drop L1 (removes ineligible " + firstWaitlisted + " with reason, promotes " + secondWaitlisted + ")",
                service.drop(cid, "L1"));
        System.out.println();
        System.out.println(formatState(service));

        System.out.println();
        System.out.println("> Restore " + firstWaitlisted + " to ACTIVE status (was removed from waitlist, so next drop leaves seat open)");
        service.setLearnerStatus(firstWaitlisted, LearnerStatus.ACTIVE);

        String secondDropTarget = capacity >= 2 ? "L2" : secondWaitlisted;
        logOp("drop " + secondDropTarget + " (waitlist is now empty -> seat stays open)",
                service.drop(cid, secondDropTarget));
        logOp("enroll " + firstWaitlisted + " again (eligible and seat is open -> enrolls directly)",
                service.enroll(cid, firstWaitlisted));
        logOp("drop " + secondDropTarget + " again (duplicate drop -> ALREADY_DROPPED)",
                service.drop(cid, secondDropTarget));
        logOp("drop " + missingPrereqId + " (never enrolled/waitlisted -> NOT_FOUND)",
                service.drop(cid, missingPrereqId));
        logOp("enroll unknown learner L999 (INVALID_REQUEST)", service.enroll(cid, "L999"));

        System.out.println();
        System.out.println("Final state:");
        System.out.println(formatState(service));
    }

    private static void runInteractiveCli(int capacity) throws IOException {
        EnrollmentService service = createSampleService(capacity);
        String defaultCourse = service.getState().courseId();

        String helpText = String.join(System.lineSeparator(),
                "Commands:",
                "  status                                          Show " + defaultCourse + " capacity, enrolled, and waitlist",
                "  learners                                        List registered learners, statuses, and completed courses",
                "  add-learner <id> <status> [completedCourses...] Register a new learner (e.g. add-learner L21 ACTIVE CS101 MATH101)",
                "  enroll <learnerId> [courseId]                   Enroll or waitlist a learner (default course: " + defaultCourse + ")",
                "  drop <learnerId> [courseId]                     Drop a learner from enrolled or waitlist",
                "  set-status <learnerId> <status>                 Set status (ACTIVE | HOLD_ACADEMIC | HOLD_ADMINISTRATIVE | INACTIVE)",
                "  grant-prereq <learnerId> <courseId>             Add a completed course to a learner",
                "  revoke-prereq <learnerId> <courseId>            Remove a completed course from a learner",
                "  help                                            Show this help",
                "  quit                                            Exit"
        );

        System.out.println("Course Enrollment CLI Prototype (Java, Policy B: Skip and Remove)");
        System.out.println(formatState(service));
        System.out.println();
        System.out.println(helpText);
        System.out.println();

        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        while (true) {
            System.out.print("enroll> ");
            String line = reader.readLine();
            if (line == null) {
                break;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] parts = trimmed.split("\\s+");
            String cmd = parts[0].toLowerCase();
            String arg1 = parts.length > 1 ? parts[1] : "";
            String arg2 = parts.length > 2 ? parts[2] : "";

            try {
                switch (cmd) {
                    case "status" -> System.out.println(formatState(service));
                    case "learners" -> {
                        for (Learner l : service.getLearners()) {
                            System.out.println("  " + l.getId() + " (" + l.getName() + "): status="
                                    + l.getStatus() + ", completed=" + l.getCompletedCourses());
                        }
                    }
                    case "add-learner" -> {
                        LearnerStatus status = LearnerStatus.valueOf(arg2.toUpperCase());
                        List<String> completed = parts.length > 3
                                ? Arrays.asList(parts).subList(3, parts.length)
                                : List.of();
                        service.addLearner(new Learner(arg1, arg1, status, completed));
                        System.out.println("Added learner " + arg1 + " (status=" + status + ", completed=" + completed + ").");
                    }
                    case "enroll" -> {
                        String courseId = arg2.isEmpty() ? defaultCourse : arg2;
                        System.out.println(service.enroll(courseId, arg1));
                    }
                    case "drop" -> {
                        String courseId = arg2.isEmpty() ? defaultCourse : arg2;
                        System.out.println(service.drop(courseId, arg1));
                    }
                    case "set-status" -> {
                        LearnerStatus status = LearnerStatus.valueOf(arg2.toUpperCase());
                        service.setLearnerStatus(arg1, status);
                        System.out.println("Updated " + arg1 + " status to " + status + ".");
                    }
                    case "grant-prereq" -> {
                        service.grantCompletedCourse(arg1, arg2);
                        System.out.println("Granted " + arg2 + " to " + arg1 + ".");
                    }
                    case "revoke-prereq" -> {
                        service.revokeCompletedCourse(arg1, arg2);
                        System.out.println("Revoked " + arg2 + " from " + arg1 + ".");
                    }
                    case "help" -> System.out.println(helpText);
                    case "quit", "exit" -> {
                        System.out.println("Goodbye.");
                        return;
                    }
                    default -> System.out.println("Unknown command '" + cmd + "'. Type 'help' for usage.");
                }
            } catch (IllegalArgumentException e) {
                System.out.println("Error: " + e.getMessage());
            }
        }
    }

    public static void main(String[] args) throws IOException {
        boolean demoMode = false;
        int capacity = DEFAULT_CAPACITY;

        for (int i = 0; i < args.length; i++) {
            if ("demo".equalsIgnoreCase(args[i])) {
                demoMode = true;
            } else if ("--capacity".equals(args[i]) && i + 1 < args.length) {
                capacity = Integer.parseInt(args[++i]);
            } else {
                System.err.println("Unknown argument: " + args[i]);
                System.err.println("Usage: java -cp out enrollment.CliApp [demo] [--capacity <n>]");
                System.exit(1);
            }
        }

        if (demoMode) {
            runDemo(capacity);
        } else {
            runInteractiveCli(capacity);
        }
    }
}
