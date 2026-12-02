Initial prompt after finalising design criteria:

Implement enrollment, dropping, and FIFO waitlist promotion for one course offering in this  starter
project. A learner may enroll only once. When the course is full, eligible learners join the waitlist. If a seat
opens, promote the earliest eligible learner. Use the starter's data model; if none is provided, a small service or
command-line prototype with an in-memory store is sufficient. 
State the prerequisite and waitlist assumptions. In particular, define whether an ineligible learner is skipped or
remains waiting, and apply that policy consistently.Code this in java
1. Capacity & Prerequisite Rules
Bounded seat capacity: The course offering has a fixed integer capacity >= 1. Enrollment succeeds only when enrolled_count < capacity.Stated prerequisite rule: A learner is eligible if and only if:The learner exists in the system and has an ACTIVE status (no administrative or academic hold).The learner's completed_courses set contains all course IDs listed in the offering's required_prerequisites.Ineligible enrollment attempt: If a learner fails the prerequisite rule, enrollment is rejected immediately—they are neither enrolled nor added to the waitlist.
2. Waitlist & FIFO Promotion Rules
Joining when full: When enrolled_count == capacity, an eligible learner is appended to the back of the FIFO waitlist.Single-entry guarantee (Idempotency):If the learner is already enrolled, return a clear "already enrolled" result without modifying state.If the learner is already waitlisted, return a clear "already waitlisted" result without adding a duplicate or changing their queue position.Promotion on drop:Dropping an enrolled learner frees one seat and immediately scans the waitlist from front to back (earliest joined first).The first learner who currently passes the eligibility check is removed from the waitlist and added to enrolled, keeping enrolled_count == capacity.Dropping a waitlisted learner removes them from the queue only; it does not free a seat or trigger promotion.
3. Documented Policy for Ineligible Waitlisted Learners 
A learner who was eligible when joining the waitlist may become ineligible before a seat opens (e.g., placed on hold or prerequisite credit revoked).  Skip and Remove: Remove the ineligible learner from the waitlist during the scan, record the reason, and promote the next eligible learner.
4. Invalid Requests & State Integrity
Scenario	                 :   Expected Result	    :   State Impact
Unknown learner or course ID :	Reject (INVALID_REQUEST): 	None
Missing/blank learner ID :	Reject (INVALID_REQUEST)  :	None
Drop a learner not enrolled or waitlisted :	Reject (NOT_FOUND / NO_OP) :	None
Duplicate drop request :	Reject (ALREADY_DROPPED / NO_OP) :	None (does not free a second seat or trigger another promotion)
Drop when waitlist is empty (or all ineligible) : Succeed (DROPPED) : enrolled_count decrements by 1; seat stays open

Do not add a frontend, course catalog, payments, identity integrations, multi-term registration,
deployment, or a new database
Do not implement separate greenfield, brownfield, and ambiguous scenarios
State the prerequisite and waitlist assumptions; do not build a configurable policy engine.
-----------------------------------------------------------------------------------------------------------------------------------------



Prompt 2:

<img width="985" height="622" alt="image" src="https://github.com/user-attachments/assets/a2d05572-79e2-4713-8aac-a2bc1bfb1d60" />

Mention what is covered in these 18 tests

---------------------------------------------------------------------------------------------------------------------------------------------------------------
Prompt 3:

what happens in the case of concurrent calls?

Right now, EnrollmentService.java is not thread-safe—it is designed for single-threaded / sequential calls and uses unsynchronized collections (LinkedHashSet, ArrayList, HashSet, LinkedHashMap) with check-then-act logic.

What happens under concurrent calls currently

If multiple threads invoke enroll, drop, setLearnerStatus, or getState simultaneously without external synchronization, race conditions can occur:


  
Capacity oversubscription: Two threads call enroll when 1 seat is left; both pass enrolledCount < capacity and both enroll, violating enrolledCount <= capacity.

  
Duplicate entries: Two concurrent enroll calls for the same learner can both pass the contains / indexOf check and add the learner to the waitlist twice (or corrupt ArrayList / LinkedHashSet internal state).

  
Double promotion or lost seats: Two concurrent drop calls can both read/remove from the front of waitlist (ArrayList) simultaneously, causing IndexOutOfBoundsException, ConcurrentModificationException, or promoting the same learner / losing a seat.

  
Inconsistent snapshots: Calling getState() or checkEligibility() concurrently with enroll, drop, or status/prerequisite changes can see torn state or throw ConcurrentModificationException.

  
How to fix it

Since this service manages one course offering in memory, the cleanest fix is to guard all public read/write operations in EnrollmentService.java with a single lock (e.g., a ReentrantLock or synchronized lock object) so each enroll, drop + Policy B promotion scan, status/prereq update, and getState() snapshot executes atomically.

Would you like me to add thread-safety to EnrollmentService along with a multi-threaded concurrency test (e.g., racing enroll and drop threads verifying capacity and FIFO invariants)?show me the change before making it directly to the file

-----------------------------------------------------------------------------------------------------------------------------------------------------------

4. Prompt 4: Do the automated tests cover below scenarios? :
   Two consecutive drops promote two learners in order.
   The head of the waitlist is ineligible.
   Capacity is 1, and capacity is 0.
   A drop from the middle of the waitlist.

---------------------------------------------------------------------------------------------------------------------------------------------------------------

5.What pre-requisites have you assumed and how can those be changed? which file?

---------------------------------------------------------------------------------------------------------------------------------------------------------------
6.Why have you kept the dropped Hash set? What will you do of this information  that they had dropped earlier?
------------------------------------------------------------
7. What if I need a project later that allows students to enroll to course A or B ?What changes do I need to make? How do you decide if course A and course B are independent or mutually exclusive?
---------------------------------------------------------------------------------------------------------------------------------------------------------------
  
   
   Did some independent testing to verify different scenarios like if a candidate is enrolled and then drops ,what is the status.
   If same candidate enrolls again and now needs to drop,does he/she get enrolled or already dropped status etc

   



