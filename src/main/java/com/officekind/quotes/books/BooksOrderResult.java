package com.officekind.quotes.books;

import java.util.List;
import java.util.UUID;

/**
 * What Books said about the order it created.
 *
 * @param orderId        the sales order's id, for the next call
 * @param orderNumber    what a person quotes on the phone
 * @param incompleteLines descriptions of the lines Books could not determine tax for; empty when
 *                       the order is ready to confirm. Books is the system of record for which
 *                       lines these are — this is only enough to tell the salesperson the order
 *                       needs finance before it can be billed.
 */
public record BooksOrderResult(UUID orderId, String orderNumber, List<String> incompleteLines) {

    public boolean needsFinance() {
        return !incompleteLines.isEmpty();
    }
}
