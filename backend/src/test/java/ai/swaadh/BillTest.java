package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.swaadh.ordering.Bill;

class BillTest {

    @Test
    void emptyBillIsZero() {
        assertThat(Bill.of(List.of())).isEqualTo(new Bill(0, 0, 0));
    }

    @Test
    void taxIsRoundedOnceNotPerLine() {
        // 5% of 9 paise is 0.45, which rounds to 0. Ten such lines owe 4.5 paise, which rounds to 5.
        assertThat(Bill.of(List.of(new Bill.Line(9, 1, 500))).taxPaise()).isZero();
        assertThat(Bill.of(Collections.nCopies(10, new Bill.Line(9, 1, 500)))).isEqualTo(new Bill(90, 5, 95));
    }

    @Test
    void differentTaxRatesAreAddedUp() {
        assertThat(Bill.of(List.of(new Bill.Line(10_000, 2, 500), new Bill.Line(25_000, 1, 0))))
                .isEqualTo(new Bill(45_000, 1_000, 46_000));
    }
}
