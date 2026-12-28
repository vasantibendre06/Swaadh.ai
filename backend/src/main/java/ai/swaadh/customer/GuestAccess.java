package ai.swaadh.customer;

import org.springframework.stereotype.Component;

import ai.swaadh.ordering.Visit;

/** Lets other parts of the app check a guest's cookie against the table in the address, the same way. */
@Component
public class GuestAccess {
    public static final String COOKIE = CustomerController.COOKIE;

    private final VisitService visits;

    GuestAccess(VisitService visits) {
        this.visits = visits;
    }

    public Visit require(String qrToken, String cookie) {
        return visits.require(qrToken, cookie);
    }
}
