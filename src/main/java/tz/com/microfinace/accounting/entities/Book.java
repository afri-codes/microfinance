package tz.com.microfinace.accounting.entities;

import java.util.EnumSet;
import java.util.Set;

/**
 * The books a journal belongs to (BP-54, BP-56). Most postings are in every book; the IFRS 9 allowance is posted to the
 * IFRS book only and the regulatory provision (BP-37) to the regulatory book only, so one ledger gives every view. The
 * local GAAP book follows IFRS or the regulatory book (the institution's basis) plus its own adjustments: three trial
 * balances from one posting.
 */
public enum Book {
    ALL, IFRS, REGULATORY, LOCAL_GAAP;

    /** The journals a report in this book reads: those in every book plus its own. Null = the IFRS book (the financial statements). */
    public static Set<Book> view(Book book) {
        return view(book, IFRS);
    }

    /** As {@link #view(Book)}, with local GAAP on the given basis (IFRS or REGULATORY). */
    public static Set<Book> view(Book book, Book localBasis) {
        if (book == LOCAL_GAAP) return EnumSet.of(ALL, LOCAL_GAAP, localBasis == REGULATORY ? REGULATORY : IFRS);
        return book == REGULATORY ? EnumSet.of(ALL, REGULATORY) : EnumSet.of(ALL, IFRS);
    }

    /** Every view, for checks that must hold in each book (balanced, account emptied). */
    public static Set<Book> views() {
        return EnumSet.of(IFRS, REGULATORY, LOCAL_GAAP);
    }
}
