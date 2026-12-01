# Setup & Run Instructions

## Prerequisites
- **Java Development Kit (JDK) 17 or higher** (`javac` and `java`).
- No external libraries, build tools, or databases are required.

## 1. Navigate to the Project Directory

```powershell
cd C:\Users\parla\.gemini\antigravity\scratch\course-enrollment-java
```

## 2. Compile Sources and Tests

```powershell
javac -d out src\enrollment\*.java test\enrollment\*.java
```

*(If your default `PATH` uses another JDK, invoke JDK 17 explicitly:)*
```powershell
& "C:\Program Files\Java\jdk-17.0.2\bin\javac.exe" -d out src\enrollment\*.java test\enrollment\*.java
```

## 3. Run the Automated Test Suite

```powershell
java -cp out enrollment.EnrollmentServiceTest
```

*(Explicit JDK 17 alternative:)*
```powershell
& "C:\Program Files\Java\jdk-17.0.2\bin\java.exe" -cp out enrollment.EnrollmentServiceTest
```

Expected output: `Summary: 21 passed, 0 failed.` (covers capacity bounds, prerequisite/hold checks, duplicate requests, FIFO promotion, Policy B skip-and-remove, invalid/repeated drops, and concurrent enroll/drop thread-safety).

## 4. Run the Prototype

### Scripted Demo (default capacity = 15)
```powershell
java -cp out enrollment.CliApp demo
```

### Interactive CLI
```powershell
# Default capacity = 15 (pre-loaded with learners L1..L20)
java -cp out enrollment.CliApp

# Custom capacity (e.g., 5)
java -cp out enrollment.CliApp --capacity 5
```

Common interactive commands:
- `status` — display current capacity, enrolled learners, FIFO waitlist, and ineligible removals
- `learners` — list registered learners, statuses, and completed prerequisites
- `enroll <learnerId>` / `drop <learnerId>` — enroll, waitlist, or drop a learner in `CS201`
- `set-status <learnerId> <ACTIVE|HOLD_ACADEMIC|HOLD_ADMINISTRATIVE|INACTIVE>` — change learner standing
- `grant-prereq <learnerId> <courseId>` / `revoke-prereq <learnerId> <courseId>` — modify completed prerequisites
- `add-learner <id> <status> [completedCourses...]` — register an additional learner
- `help` / `quit`

## 5. Clean Build Output (Optional)

```powershell
Remove-Item -Recurse -Force out
```
