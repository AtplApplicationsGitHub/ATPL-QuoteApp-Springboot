package com.officekind.quotes.books;

import com.officekind.quotes.quote.entity.QuoteDetail;
import com.officekind.quotes.quote.entity.QuoteHeader;
import lombok.Getter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * What OK Quotes sends Books to turn an accepted quote into a sales order.
 *
 * <p><strong>There are no tax fields, and their absence is the contract.</strong> Books determines
 * {@code taxGroupId}, {@code taxPercent}, {@code hsnSacCode}, {@code supplyType} and
 * {@code placeOfSupply} itself, from the line's item or the tenant's defaults and registration. A
 * sales app asserting a tax rate is how two systems come to disagree about what a customer owes, so
 * this one does not have an opinion to assert. Sending the fields and having Books ignore them
 * would be worse than not sending them: it would look like they mattered.
 *
 * <p>Prices, though, are ours and are not re-read. The customer accepted a unit price and a
 * discount on a particular day; Books takes those unchanged even if the price list has moved since.
 */
@Getter
public final class BooksOrderRequest {

    private final UUID quoteId;
    private final String quoteNumber;
    private final String tenantId;
    private final UUID customerAccountId;
    private final String currency;
    private final LocalDate expectedDate;
    private final String notes;
    private final List<Line> lines;

    private BooksOrderRequest(UUID quoteId, String quoteNumber, String tenantId,
                              UUID customerAccountId, String currency, LocalDate expectedDate,
                              String notes, List<Line> lines) {
        this.quoteId = quoteId;
        this.quoteNumber = quoteNumber;
        this.tenantId = tenantId;
        this.customerAccountId = customerAccountId;
        this.currency = currency;
        this.expectedDate = expectedDate;
        this.notes = notes;
        this.lines = lines;
    }

    /**
     * One order line per quote line, in a stable order.
     *
     * <p>{@code itemId} is absent here because the quote has no item reference to give — a
     * salesperson quotes work that is not yet a catalogue item, and Books accepts a line on its
     * description alone. When OK Quotes gains an item picker this is where its id goes, and Books
     * will then take the HSN code and unit of measure from the item rather than from us.
     */
    public record Line(UUID quoteLineId,
                       UUID itemId,
                       String description,
                       BigDecimal quantity,
                       BigDecimal unitPrice,
                       BigDecimal discountPercent) {
    }

    /** Builds the request from the quote as stored. Lines come out in creation order. */
    public static BooksOrderRequest from(QuoteHeader quote) {
        List<Line> lines = new ArrayList<>();
        quote.getQuoteDetails().stream()
                .sorted(Comparator.comparing(QuoteDetail::getCreatedDatetime,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(d -> d.getSlNo().toString()))
                .forEach(d -> lines.add(new Line(
                        d.getSlNo(),
                        null,
                        d.getItemDesc(),
                        d.getItemQuantity() == null ? null : BigDecimal.valueOf(d.getItemQuantity()),
                        d.getItemUnitRate(),
                        d.getItemDiscount())));

        return new BooksOrderRequest(
                quote.getQuoteId(),
                quote.getQuoteRef(),
                quote.getTenantId(),
                quote.getCustomerPartyId(),
                quote.getCurrency(),
                quote.getValidUntil(),
                null,
                List.copyOf(lines));
    }

    /**
     * The string the webhook signature covers, in a fixed order with the tenant first.
     *
     * <p>Books' existing webhook signs four header fields. This one signs the lines too, because
     * they carry the money: without them a body altered in transit could change a quantity or a
     * unit price and still verify. The Books side must build this identically — it is the one part
     * of the contract that can fail quietly if the two disagree, which is why every number is
     * formatted explicitly rather than left to {@code BigDecimal.toString()}, where 1.5 and 1.50
     * are the same value and different text.
     */
    public String signedPayload() {
        StringBuilder sb = new StringBuilder()
                .append(tenantId).append('\n')
                .append(quoteId).append('\n')
                .append(quoteNumber).append('\n')
                .append(customerAccountId).append('\n')
                .append(lines.size());
        for (Line line : lines) {
            sb.append('\n')
                    .append(line.quoteLineId()).append('|')
                    .append(amount(line.quantity())).append('|')
                    .append(amount(line.unitPrice())).append('|')
                    .append(amount(line.discountPercent()));
        }
        return sb.toString();
    }

    /** Four decimal places, plain notation, never an exponent. Null reads as "0.0000", not "null". */
    private static String amount(BigDecimal value) {
        BigDecimal scaled = (value == null ? BigDecimal.ZERO : value).setScale(4, RoundingMode.HALF_UP);
        return scaled.toPlainString();
    }
}
