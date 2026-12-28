package ai.swaadh.feedback;

import ai.swaadh.common.Tenant;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.Complaint;
import ai.swaadh.model.ComplaintRepository;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.GuestRepository;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.Rating;
import ai.swaadh.model.RatingRepository;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;
import ai.swaadh.ordering.Billing;
import ai.swaadh.ordering.OrderService;
import ai.swaadh.ordering.Visit;

/** Complaints, with staff replies, and a star rating once the bill is paid. */
@Service
public class FeedbackService {
    private static final int MAX_TEXT = 500;
    private static final int MAX_REPLY = 300;
    private static final int MAX_OPEN = 5;
    /** How long after staff close the table a phone can still rate the visit. */
    public static final Duration RATE_AFTER_CLOSE = Duration.ofHours(6);

    public record GuestComplaint(long id, String text, Complaint.Status status, String reply, Instant createdAt) {}
    public record StaffComplaint(long id, int table, int guest, String text, String reply, Instant createdAt) {}
    /** allowed: the bill is paid and this phone hasn't rated yet. */
    public record RatingState(boolean allowed, Integer stars) {}

    private final TableSessionRepository sessions;
    private final ComplaintRepository complaints;
    private final RatingRepository ratings;
    private final CustomerOrderRepository orders;
    private final DiningTableRepository tables;
    private final GuestRepository guests;
    private final Billing billing;
    private final LiveUpdates live;

    FeedbackService(TableSessionRepository sessions, ComplaintRepository complaints, RatingRepository ratings,
            CustomerOrderRepository orders, DiningTableRepository tables, GuestRepository guests, Billing billing,
            LiveUpdates live) {
        this.sessions = sessions;
        this.complaints = complaints;
        this.ratings = ratings;
        this.orders = orders;
        this.tables = tables;
        this.guests = guests;
        this.billing = billing;
        this.live = live;
    }

    @Transactional
    public long complain(Visit visit, String textValue) {
        TableSession session = OrderService.lockOpen(sessions, visit);
        String text = textValue == null ? "" : textValue.strip();
        if (text.isEmpty()) {
            throw Problem.invalid("Please tell us what went wrong.");
        }
        if (text.length() > MAX_TEXT) {
            throw Problem.invalid("Please keep it under " + MAX_TEXT + " characters.");
        }
        if (complaints.countBySessionIdAndStatus(session.id, Complaint.Status.OPEN) >= MAX_OPEN) {
            throw Problem.conflict("too_many", "Staff are already looking at your table's complaints. Please ask a member of staff.");
        }
        Complaint complaint = new Complaint();
        complaint.sessionId = session.id;
        complaint.guestId = visit.guestId();
        complaint.text = text;
        complaint.status = Complaint.Status.OPEN;
        complaint.reply = "";
        complaint.createdAt = Instant.now();
        complaints.save(complaint);
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.STAFF);
        return complaint.id;
    }

    /** Staff reply to the guest, and mark it resolved when it is. */
    @Transactional
    public void answer(long id, String replyText, boolean resolve) {
        String reply = replyText == null ? "" : replyText.strip();
        if (reply.length() > MAX_REPLY) {
            throw Problem.invalid("Please keep the reply under " + MAX_REPLY + " characters.");
        }
        if (reply.isEmpty() && !resolve) {
            throw Problem.invalid("Write a reply, or mark it resolved.");
        }
        long sessionId = complaints.findSessionId(id).orElseThrow(() -> Problem.notFound("That complaint no longer exists."));
        TableSession session = sessions.lock(sessionId).orElseThrow();
        Complaint complaint = complaints.findById(id).orElseThrow();
        if (complaint.status == Complaint.Status.RESOLVED) {
            throw Problem.conflict("already_resolved", "That complaint has already been resolved.");
        }
        if (!reply.isEmpty()) {
            complaint.reply = reply;
        }
        if (resolve) {
            complaint.status = Complaint.Status.RESOLVED;
            complaint.resolvedAt = Instant.now();
        }
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.STAFF);
    }

    public List<GuestComplaint> forGuest(long sessionId) {
        return complaints.findBySessionIdOrderById(sessionId).stream()
                .map(c -> new GuestComplaint(c.id, c.text, c.status, c.reply, c.createdAt)).toList();
    }

    @Transactional(readOnly = true)
    public List<StaffComplaint> open() {
        List<Complaint> list = complaints.findByStatusOrderByCreatedAt(Complaint.Status.OPEN);
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, Integer> tableNumbers = tables.findByRestaurantId(Tenant.id()).stream().collect(Collectors.toMap(t -> t.id, t -> t.number));
        Map<Long, Integer> tableOf = sessions.findAllById(list.stream().map(c -> c.sessionId).distinct().toList()).stream()
                .filter(s -> tableNumbers.containsKey(s.tableId))
                .collect(Collectors.toMap(s -> s.id, s -> tableNumbers.get(s.tableId)));
        list = list.stream().filter(c -> tableOf.containsKey(c.sessionId)).toList();
        Map<Long, Integer> guestNumbers = guests.findAllById(list.stream().map(c -> c.guestId).distinct().toList()).stream()
                .collect(Collectors.toMap(g -> g.id, g -> g.number));
        return list.stream().map(c -> new StaffComplaint(c.id, tableOf.get(c.sessionId), guestNumbers.get(c.guestId),
                c.text, c.reply, c.createdAt)).toList();
    }

    /** Works while the table is open and for a few hours after staff close it, once the bill is settled. */
    @Transactional
    public void rate(long sessionId, long guestId, int stars, String commentText) {
        TableSession session = sessions.lock(sessionId).orElseThrow();
        if (stars < 1 || stars > 5) {
            throw Problem.invalid("Choose 1 to 5 stars.");
        }
        String comment = commentText == null ? "" : commentText.strip();
        if (comment.length() > MAX_TEXT) {
            throw Problem.invalid("Please keep it under " + MAX_TEXT + " characters.");
        }
        if (!canRate(session)) {
            throw Problem.conflict("not_paid", "You can rate your visit once the bill is paid.");
        }
        if (ratings.findByGuestId(guestId).isPresent()) {
            throw Problem.conflict("already_rated", "Thank you, you've already rated this visit.");
        }
        Rating rating = new Rating();
        rating.sessionId = sessionId;
        rating.guestId = guestId;
        rating.stars = stars;
        rating.comment = comment;
        rating.createdAt = Instant.now();
        ratings.save(rating);
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.STAFF);
    }

    public RatingState rating(TableSession session, long guestId) {
        Optional<Rating> given = ratings.findByGuestId(guestId);
        return new RatingState(given.isEmpty() && canRate(session), given.map(r -> r.stars).orElse(null));
    }

    /** Something was served and nothing is owed. A closed visit always had its bill settled. */
    private boolean canRate(TableSession session) {
        if (session.closedAt != null) {
            return session.closedAt.isAfter(Instant.now().minus(RATE_AFTER_CLOSE))
                    && orders.findBySessionIdOrderById(session.id).stream().anyMatch(o -> o.status == OrderStatus.SERVED);
        }
        boolean served = orders.findBySessionIdOrderById(session.id).stream().anyMatch(o -> o.status == OrderStatus.SERVED);
        return served && billing.account(session.id).duePaise() <= 0;
    }
}
