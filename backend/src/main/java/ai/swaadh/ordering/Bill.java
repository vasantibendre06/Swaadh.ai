package ai.swaadh.ordering;

import java.util.List;
import java.util.TreeMap;

/** Totals in paise. This is the only place that works out tax. */
public record Bill(long subtotalPaise, long taxPaise, long totalPaise) {
    public record Line(long unitPricePaise, int quantity, int taxBasisPoints) {}

    /** Adds up each tax rate first and rounds half a paisa up once per rate, so small lines don't build up errors. */
    public static Bill of(List<Line> lines) {
        long subtotal = 0;
        TreeMap<Integer, Long> taxable = new TreeMap<>();
        for (Line line : lines) {
            long amount = Math.multiplyExact(line.unitPricePaise(), (long) line.quantity());
            subtotal = Math.addExact(subtotal, amount);
            taxable.merge(line.taxBasisPoints(), amount, Math::addExact);
        }
        long tax = taxable.entrySet().stream()
                .mapToLong(rate -> Math.floorDiv(Math.multiplyExact(rate.getValue(), (long) rate.getKey()) + 5_000, 10_000L))
                .sum();
        return new Bill(subtotal, tax, subtotal + tax);
    }
}
