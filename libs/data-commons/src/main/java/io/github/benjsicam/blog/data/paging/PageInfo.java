package io.github.benjsicam.blog.data.paging;

/** Where a page of records starts and ends, and whether there are records before and after it. */
public record PageInfo(String startCursor, String endCursor, boolean hasNextPage, boolean hasPreviousPage) {

    /** The page info as the services' RPCs return it: an empty page has empty cursors. */
    public io.github.benjsicam.blog.proto.commons.PageInfo toProto() {
        return io.github.benjsicam.blog.proto.commons.PageInfo.newBuilder()
                .setStartCursor(startCursor == null ? "" : startCursor)
                .setEndCursor(endCursor == null ? "" : endCursor)
                .setHasNextPage(hasNextPage)
                .setHasPreviousPage(hasPreviousPage)
                .build();
    }
}
