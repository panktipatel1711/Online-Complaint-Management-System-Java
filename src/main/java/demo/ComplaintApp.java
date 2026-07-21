package demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.*;
import jakarta.validation.*;
import jakarta.annotation.PostConstruct;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.security.SecureRandom;

@SpringBootApplication
@RestController
@RequestMapping("/api")
@Validated
public class ComplaintApp {

    public static void main(String[] args) {
        SpringApplication.run(ComplaintApp.class, args);
    }

    private final Map<Long, User> users = new ConcurrentHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<Long, Complaint> complaints = new ConcurrentHashMap<>();
    private final Map<Long, List<Comment>> comments = new ConcurrentHashMap<>();

    private final AtomicLong userSeq = new AtomicLong(100);
    private final AtomicLong compSeq = new AtomicLong(1000);
    private final AtomicLong commentSeq = new AtomicLong(5000);

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private static final SecureRandom RNG = new SecureRandom();

    @PostConstruct
    public void init() {
        createUser("System Admin", "admin@example.com", "admin123", Role.ADMIN);
        createUser("John Student", "user@example.com", "user123", Role.USER);
    }

    private User createUser(String name, String email, String pass, Role role) {
        long id = userSeq.incrementAndGet();
        User u = new User(id, name, email, pass, role);
        users.put(id, u);
        return u;
    }

    public enum Role { USER, ADMIN }
    public enum Priority { Low, Medium, High, Critical }
    public enum Category { Facility, IT, Academic, Finance, Other }
    public enum Status { OPEN, IN_PROGRESS, RESOLVED, CLOSED }

    public record User(long id, String name, String email, String password, Role role) {}
    public record Session(String token, long userId, Role role, Instant createdAt) {}

    public static class Complaint {
        public final long id;
        public final long userId;
        public String title;
        public String description;
        public Category category;
        public Priority priority;
        public Status status;
        public Instant createdAt;
        public Instant updatedAt;
        public Long assignee;

        public Complaint(long id, long userId, String title, String description, Category category, Priority priority) {
            this.id = id;
            this.userId = userId;
            this.title = title;
            this.description = description;
            this.category = category;
            this.priority = priority;
            this.status = Status.OPEN;
            this.createdAt = Instant.now();
            this.updatedAt = this.createdAt;
        }
    }

    public static class Comment {
        public final long id;
        public final long complaintId;
        public final long authorId;
        public final String text;
        public final Instant createdAt;

        public Comment(long id, long complaintId, long authorId, String text) {
            this.id = id;
            this.complaintId = complaintId;
            this.authorId = authorId;
            this.text = text;
            this.createdAt = Instant.now();
        }
    }

    public record RegisterReq(@NotBlank String name, @Email String email, @Size(min = 4) String password) {}
    public record LoginReq(@Email String email, @NotBlank String password) {}
    public record LoginRes(String token, long userId, Role role) {}
    public record CreateComplaintReq(
        @Size(min = 3) String title, 
        @Size(min = 10) String description, 
        @NotNull Category category, 
        @NotNull Priority priority
    ) {}
    public record ComplaintRes(
        long id, long userId, String title, String description,
        Category category, Priority priority, Status status,
        Instant createdAt, Instant updatedAt, Long assignee,
        List<CommentRes> comments
    ) {}
    public record CommentReq(@Size(min = 2) String text) {}
    public record CommentRes(long id, long authorId, String authorName, String text, Instant createdAt) {}
    public record AssignReq(@NotNull Long assigneeId) {}
    public record StatusReq(@NotNull Status status) {}

    private Optional<Session> resolveSession(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        return Optional.ofNullable(sessions.get(token));
    }

    private String newToken() {
        byte[] b = new byte[24];
        RNG.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private void checkAdmin(Session s) {
        if (s.role() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied: Admin role required.");
        }
    }

    @PostMapping("/users/register")
    public ResponseEntity<?> register(@RequestBody RegisterReq req) {
        var violations = validator.validate(req);
        if (!violations.isEmpty()) return badRequest(violations);
        boolean exists = users.values().stream().anyMatch(u -> u.email().equalsIgnoreCase(req.email()));
        if (exists) throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered.");
        User u = createUser(req.name(), req.email(), req.password(), Role.USER);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", u.id(), "email", u.email()));
    }

    @PostMapping("/auth/login")
    public ResponseEntity<LoginRes> login(@RequestBody LoginReq req) {
        User u = users.values().stream()
                .filter(x -> x.email().equalsIgnoreCase(req.email()) && x.password().equals(req.password()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials provided."));
        String token = newToken();
        sessions.put(token, new Session(token, u.id(), u.role(), Instant.now()));
        return ResponseEntity.ok(new LoginRes(token, u.id(), u.role()));
    }

    @GetMapping("/complaints/mine")
    public List<ComplaintRes> myComplaints(@RequestHeader("X-Auth") String token) {
        Session s = resolveSession(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication token missing or invalid."));
        return complaints.values().stream()
                .filter(c -> c.userId == s.userId())
                .sorted(Comparator.comparing(c -> c.createdAt))
                .map(this::toRes)
                .collect(Collectors.toList());
    }

    @PostMapping("/complaints")
    public ComplaintRes createComplaint(@RequestHeader("X-Auth") String token, @RequestBody CreateComplaintReq req) {
        Session s = resolveSession(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication token missing or invalid."));
        var violations = validator.validate(req);
        if (!violations.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, joinViolations(violations));
        long id = compSeq.incrementAndGet();
        Complaint c = new Complaint(id, s.userId(), req.title(), req.description(), req.category(), req.priority());
        complaints.put(id, c);
        comments.put(id, new ArrayList<>());
        return toRes(c);
    }

    @GetMapping("/complaints/{id}")
    public ComplaintRes getComplaint(@RequestHeader("X-Auth") String token, @PathVariable long id) {
        resolveSession(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication token missing or invalid."));
        Complaint c = complaints.get(id);
        if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Complaint ID not found.");
        return toRes(c);
    }

    @PostMapping("/complaints/{id}/comments")
    public ComplaintRes addComment(@RequestHeader("X-Auth") String token, @PathVariable long id, @RequestBody CommentReq req) {
        Session s = resolveSession(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication token missing or invalid."));
        var violations = validator.validate(req);
        if (!violations.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, joinViolations(violations));
        Complaint c = complaints.get(id);
        if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Complaint ID not found.");
        long cid = commentSeq.incrementAndGet();
        Comment cm = new Comment(cid, id, s.userId(), req.text());
        comments.get(id).add(cm);
        c.updatedAt = Instant.now();
        return toRes(c);
    }

    @PatchMapping("/complaints/{id}/assign")
    public ComplaintRes assign(@RequestHeader("X-Auth") String token, @PathVariable long id, @RequestBody AssignReq req) {
        Session s = resolveSession(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication token missing or invalid."));
        checkAdmin(s);
        Complaint c = complaints.get(id);
        if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Complaint ID not found.");
        User target = users.get(req.assigneeId());
        if (target == null || target.role() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assignee must be a registered administrator.");
        }
        c.assignee = target.id();
        c.status = Status.IN_PROGRESS;
        c.updatedAt = Instant.now();
        return toRes(c);
    }

    @PatchMapping("/complaints/{id}/status")
    public ComplaintRes changeStatus(@RequestHeader("X-Auth") String token, @PathVariable long id, @RequestBody StatusReq req) {
        Session s = resolveSession(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication token missing or invalid."));
        Complaint c = complaints.get(id);
        if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Complaint ID not found.");
        if (s.role() == Role.ADMIN) {
            if (req.status() == Status.OPEN) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot revert status to OPEN.");
            }
            c.status = req.status();
        } else {
            if (c.userId != s.userId()) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Unauthorized: You do not own this complaint.");
            }
            if (req.status() != Status.CLOSED || c.status != Status.RESOLVED) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Users can only CLOSE complaints that are in RESOLVED status.");
            }
            c.status = Status.CLOSED;
        }
        c.updatedAt = Instant.now();
        return toRes(c);
    }

    @GetMapping("/complaints/search")
    public List<ComplaintRes> search(
            @RequestHeader("X-Auth") String token,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q) {
        Session s = resolveSession(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication token missing or invalid."));
        checkAdmin(s);
        return complaints.values().stream()
                .filter(c -> status == null || c.status.name().equalsIgnoreCase(status))
                .filter(c -> category == null || c.category.name().equalsIgnoreCase(category))
                .filter(c -> q == null || c.title.toLowerCase().contains(q.toLowerCase()) || c.description.toLowerCase().contains(q.toLowerCase()))
                .sorted(Comparator.comparing(c -> c.createdAt))
                .map(this::toRes)
                .collect(Collectors.toList());
    }

    private ComplaintRes toRes(Complaint c) {
        List<CommentRes> list = comments.getOrDefault(c.id, List.of()).stream()
                .sorted(Comparator.comparing(cm -> cm.createdAt))
                .map(cm -> new CommentRes(cm.id, cm.authorId, users.get(cm.authorId).name(), cm.text, cm.createdAt))
                .collect(Collectors.toList());
        return new ComplaintRes(
                c.id, c.userId, c.title, c.description, c.category, c.priority, c.status,
                c.createdAt, c.updatedAt, c.assignee, list
        );
    }

    private ResponseEntity<Map<String, Object>> badRequest(Set<ConstraintViolation<Object>> violations) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", joinViolations(violations)));
    }

    private String joinViolations(Set<? extends ConstraintViolation<?>> violations) {
        return violations.stream().map(v -> v.getPropertyPath() + " " + v.getMessage()).collect(Collectors.joining("; "));
    }
}
