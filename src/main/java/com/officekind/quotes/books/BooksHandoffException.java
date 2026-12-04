package com.officekind.quotes.books;

/**
 * The hand-off to Books did not happen.
 *
 * <p>Carries a message meant for a salesperson to read, because it is stored on the quote and shown
 * next to the failed hand-off. {@code alreadyOrdered} separates the one failure that is not a
 * failure of ours: Books refusing because the quote's quantity is already on an order, which means
 * the work is done and something double-sent.
 */
public class BooksHandoffException extends RuntimeException {

    private final boolean alreadyOrdered;

    public BooksHandoffException(String message, boolean alreadyOrdered) {
        super(message);
        this.alreadyOrdered = alreadyOrdered;
    }

    public BooksHandoffException(String message, Throwable cause) {
        super(message, cause);
        this.alreadyOrdered = false;
    }

    public boolean isAlreadyOrdered() {
        return alreadyOrdered;
    }
}
