package io.github.benjsicam.blog.gateway.auth;

import io.github.benjsicam.blog.proto.user.User;

/**
 * What a valid refresh token identifies: its account, its session (the {@code fam} claim), itself (the {@code jti}
 * claim) and the account's token version it was issued under (the {@code ver} claim).
 */
public record RefreshSession(User user, String session, String tokenId, long version) {
}
