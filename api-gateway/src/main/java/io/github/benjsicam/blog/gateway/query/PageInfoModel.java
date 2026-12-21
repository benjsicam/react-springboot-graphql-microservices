package io.github.benjsicam.blog.gateway.query;

import io.github.benjsicam.blog.proto.commons.PageInfo;

/** The PageInfo of a connection. */
public record PageInfoModel(String startCursor, String endCursor, boolean hasNextPage, boolean hasPreviousPage) {

    public static PageInfoModel of(PageInfo pageInfo) {
        return new PageInfoModel(pageInfo.getStartCursor(), pageInfo.getEndCursor(), pageInfo.getHasNextPage(),
                pageInfo.getHasPreviousPage());
    }
}
