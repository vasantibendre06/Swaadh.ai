package ai.swaadh.assistance;

import ai.swaadh.common.Tenant;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.GuestRepository;
import ai.swaadh.model.ServiceRequest;
import ai.swaadh.model.ServiceRequest.Kind;
import ai.swaadh.model.ServiceRequest.Status;
import ai.swaadh.model.ServiceRequestRepository;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;
import ai.swaadh.ordering.OrderService;
import ai.swaadh.ordering.Visit;

/** One-tap requests from guests, and staff answering them. */
@Service
public class AssistanceService {
    private static final int MAX_REPLY = 200;

    public record GuestView(long id, Kind kind, Status status, String reply, Instant createdAt) {}
    public record StaffView(long id, int table, int guest, Kind kind, Status status, String note, String reply,
            Instant createdAt) {}

    private final TableSessionRepository sessions;
    private final ServiceRequestRepository requests;
    private final DiningTableRepository tables;
    private final GuestRepository guests;
    private final LiveUpdates live;

    AssistanceService(TableSessionRepository sessions, ServiceRequestRepository requests, DiningTableRepository tables,
            GuestRepository guests, LiveUpdates live) {
        this.sessions = sessions;
        this.requests = requests;
        this.tables = tables;
        this.guests = guests;
        this.live = live;
    }

    /** Asking again for something already on its way doesn't create a second request. */
    @Transactional
    public long ask(Visit visit, Kind kind) {
        return ask(visit, kind, "");
    }

    /** The note tells staff why, for example "Allergy question: ...". It is added to an open request of the same kind. */
    @Transactional
    public long ask(Visit visit, Kind kind, String noteText) {
        String note = noteText == null ? "" : noteText.strip();
        if (kind == null) {
            throw Problem.invalid("Choose what you need.");
        }
        TableSession session = OrderService.lockOpen(sessions, visit);
        for (ServiceRequest existing : requests.findBySessionIdOrderById(session.id)) {
            if (existing.kind == kind && existing.status != Status.DONE) {
                if (!note.isEmpty() && !existing.note.contains(note)) {
                    existing.note = clip(existing.note.isEmpty() ? note : existing.note + " | " + note);
                    live.changed(LiveUpdates.STAFF);
                }
                return existing.id;
            }
        }
        ServiceRequest request = new ServiceRequest();
        request.sessionId = session.id;
        request.guestId = visit.guestId();
        request.kind = kind;
        request.status = Status.OPEN;
        request.note = clip(note);
        request.reply = "";
        request.createdAt = Instant.now();
        requests.save(request);
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.STAFF);
        return request.id;
    }

    /** Requests from this visit that are still open, or were finished in the last 10 minutes. */
    private static String clip(String text) {
        return text.length() <= 300 ? text : text.substring(0, 299) + "…";
    }

    public List<GuestView> forGuest(long sessionId) {
        Instant recent = Instant.now().minusSeconds(600);
        return requests.findBySessionIdOrderById(sessionId).stream()
                .filter(r -> r.status != Status.DONE || r.doneAt.isAfter(recent))
                .map(r -> new GuestView(r.id, r.kind, r.status, r.reply, r.createdAt)).toList();
    }

    public List<StaffView> open() {
        List<ServiceRequest> list = requests.findByStatusInOrderByCreatedAt(List.of(Status.OPEN, Status.ON_THE_WAY));
        Map<Long, Integer> tableNumbers = tables.findByRestaurantId(Tenant.id()).stream().collect(Collectors.toMap(t -> t.id, t -> t.number));
        Map<Long, Integer> tableOf = sessions.findAllById(list.stream().map(r -> r.sessionId).distinct().toList()).stream()
                .filter(s -> tableNumbers.containsKey(s.tableId))
                .collect(Collectors.toMap(s -> s.id, s -> tableNumbers.get(s.tableId)));
        list = list.stream().filter(r -> tableOf.containsKey(r.sessionId)).toList();
        Map<Long, Integer> guestNumbers = guests.findAllById(list.stream().map(r -> r.guestId).distinct().toList()).stream()
                .collect(Collectors.toMap(g -> g.id, g -> g.number));
        return list.stream().map(r -> new StaffView(r.id, tableOf.get(r.sessionId), guestNumbers.get(r.guestId), r.kind,
                r.status, r.note, r.reply, r.createdAt)).toList();
    }

    /** Staff tap "On my way" or "Done", optionally with a short message for the guest. */
    @Transactional
    public void answer(long id, Status next, String replyText) {
        if (next != Status.ON_THE_WAY && next != Status.DONE) {
            throw Problem.invalid("Choose On my way or Done.");
        }
        String reply = replyText == null ? "" : replyText.strip();
        if (reply.length() > MAX_REPLY) {
            throw Problem.invalid("Please keep the reply under " + MAX_REPLY + " characters.");
        }
        long sessionId = requests.findSessionId(id).orElseThrow(() -> Problem.notFound("That request no longer exists."));
        TableSession session = sessions.lock(sessionId).orElseThrow();
        ServiceRequest request = requests.findById(id).orElseThrow();
        if (request.status == Status.DONE) {
            throw Problem.conflict("already_done", "That request has already been done.");
        }
        request.status = next;
        if (!reply.isEmpty()) {
            request.reply = reply;
        }
        if (next == Status.ON_THE_WAY && request.acknowledgedAt == null) {
            request.acknowledgedAt = Instant.now();
        }
        if (next == Status.DONE) {
            request.doneAt = Instant.now();
        }
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.STAFF);
    }

    /** When a table closes, anything still open is finished. */
    public void finishAll(long sessionId) {
        for (ServiceRequest request : requests.findBySessionIdOrderById(sessionId)) {
            if (request.status != Status.DONE) {
                request.status = Status.DONE;
                request.doneAt = Instant.now();
            }
        }
    }
}
