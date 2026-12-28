package ai.swaadh.owner;

import ai.swaadh.common.Tenant;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.config.AppSettings;
import ai.swaadh.model.Payment;
import ai.swaadh.model.ReturnRequest;
import ai.swaadh.model.TableSessionRepository;
import ai.swaadh.ordering.Billing;

/**
 * The owner's figures. Money counts when it is recorded: payments minus refunds, by the restaurant's own day.
 * Everything is read from the database each time, so it always matches the bills.
 */
@Service
public class OwnerService {
    /** Joins x (anything with a session_id) to its table, keeping only the current restaurant\'s. */
    private static final String MINE = " join table_session s on s.id = x.session_id join dining_table t on t.id = s.table_id and t.restaurant_id = ? ";
    /** The periods the owner can choose. */
    public static final List<Integer> PERIODS = List.of(7, 30);
    private static final int TOP = 5;
    private static final int RECENT = 10;

    /**
     * week is the chosen period (7 or 30 days, ending today). previousNetPaise is the same length of time just
     * before it, for comparison. busiestHours counts guests' orders by the hour they were placed, in that period.
     */
    public record Report(String timeZone, Instant generatedAt, int periodDays, Period today, Period week,
            long previousNetPaise, List<Day> days, List<Hour> busiestHours, List<DishSales> topDishes, Returns returns,
            Ratings ratings, OpenNow openNow) {}
    public record Hour(int hour, int orders) {}
    /** visits: tables closed in the period. averageBillPaise: what those visits paid, on average. */
    public record Period(long salesPaise, long refundsPaise, long netPaise, Map<Payment.Method, Long> byMethod,
            int visits, long averageBillPaise) {}
    public record Day(LocalDate date, long netPaise, int visits) {}
    /** Paid dishes only: cancelled, returned and free remakes don't count. Revenue is before tax. */
    public record DishSales(String name, int quantity, long revenuePaise) {}
    public record Returns(int returned, int remade, int exchanged, long offTheBillPaise, List<ReturnLine> recent) {}
    public record ReturnLine(Instant at, int table, String dish, int quantity, ReturnRequest.Kind kind, String reason) {}
    public record Ratings(int count, Double average, List<Integer> byStars, List<Comment> recent) {}
    public record Comment(Instant at, int table, int stars, String comment) {}
    public record OpenNow(int tables, long unpaidPaise) {}

    private final JdbcTemplate db;
    private final AppSettings settings;
    private final TableSessionRepository sessions;
    private final Billing billing;

    private final ai.swaadh.model.DiningTableRepository tables;

    OwnerService(JdbcTemplate db, AppSettings settings, TableSessionRepository sessions, Billing billing,
            ai.swaadh.model.DiningTableRepository tables) {
        this.tables = tables;
        this.db = db;
        this.settings = settings;
        this.sessions = sessions;
        this.billing = billing;
    }

    @Transactional(readOnly = true)
    public Report report(int periodDays) {
        if (!PERIODS.contains(periodDays)) {
            throw ai.swaadh.common.Problem.invalid("Choose 7 or 30 days.");
        }
        final int DAYS = periodDays;
        ZoneId zone = settings.timeZone();
        Instant now = Instant.now();
        LocalDate today = LocalDate.now(zone);
        Instant todayStart = today.atStartOfDay(zone).toInstant();
        Instant weekStart = today.minusDays(DAYS - 1).atStartOfDay(zone).toInstant();
        Timestamp from = Timestamp.from(weekStart);
        Timestamp before = Timestamp.from(today.minusDays(2L * DAYS - 1).atStartOfDay(zone).toInstant());
        long previousNet = db.queryForObject("""
                select coalesce(sum(case when x.kind = 'PAYMENT' then x.amount_paise else -x.amount_paise end), 0)
                from payment x""" + MINE + "where x.recorded_at >= ? and x.recorded_at < ?", Long.class, Tenant.id(), before, from);
        int[] perHour = new int[24];
        db.query("select x.placed_at from customer_order x" + MINE + "where x.placed_at >= ? and x.reason is null and x.status <> 'CANCELLED'",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    perHour[rs.getTimestamp(1).toInstant().atZone(zone).getHour()]++;
                }, Tenant.id(), from);
        List<Hour> hours = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            if (perHour[h] > 0) {
                hours.add(new Hour(h, perHour[h]));
            }
        }

        record Money(Instant at, Payment.Kind kind, Payment.Method method, long paise) {}
        List<Money> payments = db.query("select x.recorded_at, x.kind, x.method, x.amount_paise from payment x" + MINE + "where x.recorded_at >= ?",
                (rs, i) -> new Money(rs.getTimestamp(1).toInstant(), Payment.Kind.valueOf(rs.getString(2)),
                        Payment.Method.valueOf(rs.getString(3)), rs.getLong(4)), Tenant.id(), from);

        // Each visit closed this week, with what it paid in total (refunds taken off).
        record Visit(Instant closedAt, long paidPaise) {}
        List<Visit> visits = db.query("""
                select s.closed_at, coalesce(sum(case when p.kind = 'PAYMENT' then p.amount_paise else -p.amount_paise end), 0)
                from table_session s join dining_table t on t.id = s.table_id and t.restaurant_id = ?
                left join payment p on p.session_id = s.id
                where s.closed_at >= ? group by s.id, s.closed_at""",
                (rs, i) -> new Visit(rs.getTimestamp(1).toInstant(), rs.getLong(2)), Tenant.id(), from);

        List<Day> days = new ArrayList<>();
        for (int d = DAYS - 1; d >= 0; d--) {
            LocalDate date = today.minusDays(d);
            Instant start = date.atStartOfDay(zone).toInstant();
            Instant end = date.plusDays(1).atStartOfDay(zone).toInstant();
            long net = payments.stream().filter(p -> !p.at().isBefore(start) && p.at().isBefore(end))
                    .mapToLong(p -> p.kind() == Payment.Kind.PAYMENT ? p.paise() : -p.paise()).sum();
            int count = (int) visits.stream().filter(v -> v.paidPaise() > 0 && !v.closedAt().isBefore(start)
                    && v.closedAt().isBefore(end)).count();
            days.add(new Day(date, net, count));
        }

        List<DishSales> top = db.query("""
                select i.dish_name, sum(i.quantity), sum(i.quantity * i.unit_price_paise)
                from order_item i join customer_order o on o.id = i.order_id
                join table_session s on s.id = o.session_id join dining_table t on t.id = s.table_id and t.restaurant_id = ?
                where o.placed_at >= ? and o.status <> 'CANCELLED' and i.status = 'ACTIVE' and i.unit_price_paise > 0
                group by i.dish_name order by sum(i.quantity) desc, sum(i.quantity * i.unit_price_paise) desc, i.dish_name""",
                (rs, i) -> new DishSales(rs.getString(1), rs.getInt(2), rs.getLong(3)), Tenant.id(), from);

        return new Report(zone.getId(), now, DAYS, period(payments.stream().filter(p -> !p.at().isBefore(todayStart))
                        .map(p -> new Object[] {p.kind(), p.method(), p.paise()}).toList(),
                        visits.stream().filter(v -> !v.closedAt().isBefore(todayStart)).map(Visit::paidPaise).toList()),
                period(payments.stream().map(p -> new Object[] {p.kind(), p.method(), p.paise()}).toList(),
                        visits.stream().map(Visit::paidPaise).toList()),
                previousNet, days, hours, top.subList(0, Math.min(TOP, top.size())), returns(from), ratings(from),
                openNow());
    }

    private static Period period(List<Object[]> payments, List<Long> visitTotals) {
        long sales = 0;
        long refunds = 0;
        Map<Payment.Method, Long> byMethod = new EnumMap<>(Payment.Method.class);
        for (Payment.Method method : Payment.Method.values()) {
            byMethod.put(method, 0L);
        }
        for (Object[] p : payments) {
            long paise = (Long) p[2];
            boolean payment = p[0] == Payment.Kind.PAYMENT;
            if (payment) {
                sales += paise;
            } else {
                refunds += paise;
            }
            byMethod.merge((Payment.Method) p[1], payment ? paise : -paise, Long::sum);
        }
        List<Long> paid = visitTotals.stream().filter(total -> total > 0).toList();
        long average = paid.isEmpty() ? 0 : Math.round(paid.stream().mapToLong(Long::longValue).sum() / (double) paid.size());
        return new Period(sales, refunds, sales - refunds, byMethod, paid.size(), average);
    }

    private Returns returns(Timestamp from) {
        Map<ReturnRequest.Kind, Integer> counts = new EnumMap<>(ReturnRequest.Kind.class);
        long[] value = {0};
        List<ReturnLine> recent = db.query("""
                select r.decided_at, t.table_number, i.dish_name, r.quantity, r.kind, r.reason, r.value_paise
                from return_request r join order_item i on i.id = r.order_item_id
                join table_session s on s.id = r.session_id join dining_table t on t.id = s.table_id and t.restaurant_id = ?
                where r.status = 'APPROVED' and r.decided_at >= ? order by r.decided_at desc""", (rs, i) -> {
            ReturnRequest.Kind kind = ReturnRequest.Kind.valueOf(rs.getString(5));
            counts.merge(kind, 1, Integer::sum);
            value[0] += rs.getLong(7);
            return new ReturnLine(rs.getTimestamp(1).toInstant(), rs.getInt(2), rs.getString(3), rs.getInt(4), kind,
                    rs.getString(6));
        }, Tenant.id(), from);
        return new Returns(counts.getOrDefault(ReturnRequest.Kind.RETURN, 0), counts.getOrDefault(ReturnRequest.Kind.REMAKE, 0),
                counts.getOrDefault(ReturnRequest.Kind.EXCHANGE, 0), value[0], recent.subList(0, Math.min(RECENT, recent.size())));
    }

    private Ratings ratings(Timestamp from) {
        Map<Integer, Integer> byStars = new HashMap<>();
        List<Comment> all = db.query("""
                select r.created_at, t.table_number, r.stars, r.comment from rating r
                join table_session s on s.id = r.session_id join dining_table t on t.id = s.table_id and t.restaurant_id = ?
                where r.created_at >= ? order by r.created_at desc""", (rs, i) -> {
            byStars.merge(rs.getInt(3), 1, Integer::sum);
            return new Comment(rs.getTimestamp(1).toInstant(), rs.getInt(2), rs.getInt(3), rs.getString(4));
        }, Tenant.id(), from);
        Double average = all.isEmpty() ? null
                : Math.round(all.stream().mapToInt(Comment::stars).average().orElse(0) * 10) / 10.0;
        List<Integer> counts = new ArrayList<>();
        for (int stars = 1; stars <= 5; stars++) {
            counts.add(byStars.getOrDefault(stars, 0));
        }
        List<Comment> withText = all.stream().filter(c -> !c.comment().isBlank()).limit(RECENT).toList();
        return new Ratings(all.size(), average, counts, withText);
    }

    private OpenNow openNow() {
        Map<Long, Long> due = new LinkedHashMap<>();
        java.util.Set<Long> mine = tables.findByRestaurantId(Tenant.id()).stream().map(t -> t.id)
                .collect(java.util.stream.Collectors.toSet());
        sessions.findByOpenTableIdNotNull().stream().filter(s -> mine.contains(s.tableId))
                .forEach(s -> due.put(s.id, Math.max(0, billing.account(s.id).duePaise())));
        return new OpenNow(due.size(), due.values().stream().mapToLong(Long::longValue).sum());
    }
}
