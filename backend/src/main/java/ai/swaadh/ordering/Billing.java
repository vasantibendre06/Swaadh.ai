package ai.swaadh.ordering;

import java.util.List;

import org.springframework.stereotype.Service;

import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.Payment;
import ai.swaadh.model.PaymentRepository;

/** What a table owes. A negative amount due means the restaurant owes the guest a refund. */
@Service
public class Billing {
    public record Account(Bill bill, long paidPaise, long duePaise) {}

    private final CustomerOrderRepository orders;
    private final OrderService orderService;
    private final PaymentRepository payments;

    Billing(CustomerOrderRepository orders, OrderService orderService, PaymentRepository payments) {
        this.orders = orders;
        this.orderService = orderService;
        this.payments = payments;
    }

    public Account account(long sessionId) {
        Bill bill = orderService.bill(orderService.itemsOf(orders.findBySessionIdOrderById(sessionId)));
        long paid = paid(payments.findBySessionIdOrderById(sessionId));
        return new Account(bill, paid, bill.totalPaise() - paid);
    }

    public static long paid(List<Payment> list) {
        return list.stream().mapToLong(p -> p.kind == Payment.Kind.PAYMENT ? p.amountPaise : -p.amountPaise).sum();
    }
}
