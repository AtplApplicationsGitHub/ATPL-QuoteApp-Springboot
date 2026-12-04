package com.officekind.quotes.books;

import java.util.List;
import java.util.UUID;

/**
 * What Books said about the order it created.
 *
 * @param orderId        the sales order's id, for the next call. Always present — it is what
 *                       identifies the order until it has a number
 * @param orderNumber    what a person quotes on the phone, or {@code null}. Books draws a sales
 *                       order's number at confirmation, because gap-free numbering cannot spend a
 *                       number on a draft that may be deleted, so a freshly created draft has
 *                       none. Absence means "not confirmed yet", not "something went wrong"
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
