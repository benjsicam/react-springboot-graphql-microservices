package io.github.benjsicam.blog.search.query;

/** The orders of search results, by their names in cursors. */
public enum SearchOrder {

    /** Best match first, then newest first: a cursor holds a score, a date and a key. */
    RELEVANCE("relevance", 2),

    /** Newest first: a cursor holds a date and a key. */
    NEWEST("newest", 1);

    private final String cursorName;

    private final int numbers;

    SearchOrder(String cursorName, int numbers) {
        this.cursorName = cursorName;
        this.numbers = numbers;
    }

    public String cursorName() {
        return cursorName;
    }

    /** How many of a cursor's sort values are numbers, before the record's key. */
    public int numbers() {
        return numbers;
    }
}
