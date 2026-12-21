package io.github.benjsicam.blog.gateway.auth;

import java.util.Map;
import java.util.Optional;

import io.github.benjsicam.blog.gateway.auth.RateLimiter.Hit;
import io.github.benjsicam.blog.gateway.config.BackgroundTasks;
import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.graphql.ErrorMessages;
import io.github.benjsicam.blog.gateway.graphql.InputLimits;
import io.github.benjsicam.blog.gateway.grpc.GrpcCalls;
import io.github.benjsicam.blog.gateway.mailer.Mailer;
import io.github.benjsicam.blog.gateway.query.Queries;
import io.github.benjsicam.blog.gateway.users.UserModel;
import io.github.benjsicam.blog.gateway.users.UserPayload;
import io.github.benjsicam.blog.proto.user.CreateUserInput;
import io.github.benjsicam.blog.proto.user.UpdateUserInput;
import io.github.benjsicam.blog.proto.user.User;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc.UsersServiceBlockingStub;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.stereotype.Controller;

/**
 * Signing up, in and out: the session cookies, the rate limits of the attempts, and password resets.
 */
@Controller
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    public record SignupUserInput(String name, String email, String password, Integer age) {
    }

    public record LoginUserInput(String email, String password) {
    }

    public record ForgotPasswordInput(String email) {
    }

    public record ResetPasswordInput(String token, String newPassword, String confirmPassword) {
    }

    private final UsersServiceBlockingStub usersService;

    private final Sessions sessions;

    private final RateLimiter rateLimiter;

    private final Passwords passwords;

    private final AuthCookies authCookies;

    private final PasswordResets passwordResets;

    private final Mailer mailer;

    private final BackgroundTasks backgroundTasks;

    public AuthController(UsersServiceBlockingStub usersService, Sessions sessions, RateLimiter rateLimiter,
            Passwords passwords, AuthCookies authCookies, PasswordResets passwordResets, Mailer mailer,
            BackgroundTasks backgroundTasks) {
        this.usersService = usersService;
        this.sessions = sessions;
        this.rateLimiter = rateLimiter;
        this.passwords = passwords;
        this.authCookies = authCookies;
        this.passwordResets = passwordResets;
        this.mailer = mailer;
        this.backgroundTasks = backgroundTasks;
    }

    @MutationMapping
    public UserPayload signup(@Argument SignupUserInput data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        InputLimits.checkLength("name", data.name(), 1, InputLimits.NAME_MAX_LENGTH);
        InputLimits.checkLength("email", data.email(), InputLimits.EMAIL_MAX_LENGTH);
        InputLimits.checkAge(data.age());

        rateLimiter.consume(RateLimit.SIGNUP_PER_IP.hit(session.clientAddress()));

        if (usersService.count(Queries.filter(Map.of("email", data.email()))).getCount() >= 1) {
            throw ApiException.userInput(ErrorMessages.EMAIL_TAKEN);
        }

        CreateUserInput.Builder input = CreateUserInput.newBuilder()
                .setName(data.name())
                .setEmail(data.email())
                .setPassword(passwords.hash(data.password()));
        if (data.age() != null) {
            input.setAge(data.age());
        }
        // The users service's unique index on email refuses a signup that raced another for the same email
        User user = GrpcCalls.unlessAlreadyExists(() -> usersService.create(input.build()),
                ApiException.userInput(ErrorMessages.EMAIL_TAKEN));

        mailer.send(Mailer.Template.WELCOME, user.getEmail(), Map.of("name", user.getName()));

        // The account's creator is the viewer of the payload, which then shows them their own email
        session.signedIn(user);
        return new UserPayload(UserModel.of(user));
    }

    @MutationMapping
    public UserPayload login(@Argument LoginUserInput data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        String account = RateLimiter.accountKey(data.email());
        String ip = session.clientAddress();
        Hit[] failures = {
            RateLimit.LOGIN_FAILURES_PER_ACCOUNT_AND_IP.hit(account + ":" + ip),
            RateLimit.LOGIN_FAILURES_PER_ACCOUNT.hit(account)
        };

        // Checked before the account is looked up, and the same for every email, known or not. Each attempt reserves
        // a failure against the account at once, so that parallel attempts cannot all pass a limit that none has
        // reached yet; a login that works gives its reservation back (with the counts cleared), so that only failures
        // count
        rateLimiter.consume(RateLimit.LOGIN_PER_IP.hit(ip));
        rateLimiter.reserve(failures);

        // An unknown email gets the same answer, after the same work, as a wrong password, so that neither the
        // message nor the response time tells whether an account exists
        User user;
        long version = 0;
        boolean passwordMatches;
        try {
            user = findByEmail(data.email()).orElse(null);
            // Read before the password is checked: a reset that changes the password after the lookup revokes it
            if (user != null) {
                version = sessions.tokenVersion(user.getId());
            }
            passwordMatches = passwords.matches(data.password(), user == null ? null : user.getPassword());
        } catch (RuntimeException e) {
            // Not a failed login, but a failed check: it does not count against the account
            releaseQuietly(failures);
            throw e;
        }

        if (user == null || !passwordMatches) {
            // The account key (a hash of the email) ties failures together without putting the email in the logs
            log.atWarn().addKeyValue("account", account).log("Login failed");
            throw ApiException.userInput(ErrorMessages.LOGIN_FAILED);
        }

        for (Hit failure : failures) {
            rateLimiter.reset(failure);
        }
        authCookies.set(session.responseCookies(), sessions.start(user, version));

        // Signed in from here on: the payload shows the user their own email
        session.signedIn(user);
        return new UserPayload(UserModel.of(user));
    }

    @MutationMapping
    public UserPayload refreshToken(@ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        RefreshSession refresh = session.requireRefreshSession();

        rateLimiter.consume(RateLimit.REFRESH_PER_IP.hit(session.clientAddress()));

        Optional<SessionTokens> tokens = sessions.rotate(refresh);
        // A refresh token works once. A second use means two holders, one of them possibly a thief: the session was
        // revoked, and both must log in again.
        if (tokens.isEmpty()) {
            log.atWarn().addKeyValue("userId", refresh.user().getId()).log("Refresh token reused: session revoked");
            authCookies.clear(session.responseCookies());
            throw ApiException.unauthenticated();
        }

        authCookies.set(session.responseCookies(), tokens.get());
        return new UserPayload(UserModel.of(refresh.user()));
    }

    /** Revokes the session of the refresh token, so that a copy of it cannot be used, and clears the cookies. */
    @MutationMapping
    public boolean logout(@ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        sessions.end(session.refreshToken());
        authCookies.clear(session.responseCookies());
        return true;
    }

    /**
     * Mails a password reset link to the account of the email, if there is one. The answer is always true, and comes
     * before the account is even looked up, so that neither it nor its timing tells whether the email has an account.
     */
    @MutationMapping
    public boolean forgotPassword(@Argument ForgotPasswordInput data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        rateLimiter.consume(
                RateLimit.FORGOT_PASSWORD_PER_IP.hit(session.clientAddress()),
                RateLimit.FORGOT_PASSWORD_PER_ACCOUNT.hit(RateLimiter.accountKey(data.email())));

        backgroundTasks.run("Password reset not sent", () -> mailPasswordReset(data.email()));
        return true;
    }

    /**
     * Sets a new password with the token of a reset link, which then stops working. Every session of the account
     * ends, as after updatePassword, and the caller logs in with the new password.
     */
    @MutationMapping
    public boolean resetPassword(@Argument ResetPasswordInput data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        rateLimiter.consume(RateLimit.RESET_PASSWORD_PER_IP.hit(session.clientAddress()));

        // Before the token is used up, so that a typo does not cost the user their link
        if (!data.newPassword().equals(data.confirmPassword())) {
            throw ApiException.userInput(ErrorMessages.RESET_PASSWORD_FAILED);
        }
        // Also before the token is used up, and before anyone is signed out: a password that is too short changes
        // nothing
        String passwordHash = passwords.hash(data.newPassword());

        PasswordResets.Claim claim = passwordResets.consume(data.token())
                .orElseThrow(() -> ApiException.userInput(ErrorMessages.INVALID_RESET_LINK));
        String userId = claim.userId();

        Optional<User> user;
        try {
            // Every session and access token ends before the password changes: if Redis fails, the password stays as
            // it was, rather than changing while stolen sessions carry on
            sessions.revokeAll(userId);
            user = GrpcCalls.ifFound(() -> usersService.update(UpdateUserInput.newBuilder()
                    .setId(userId)
                    .setData(User.newBuilder().setPassword(passwordHash))
                    .build()));
        } catch (RuntimeException e) {
            // The password did not change: the link works again, until its deadline, so that the user can retry
            try {
                claim.restore();
            } catch (RuntimeException restoreError) {
                log.error("Failed to restore a password reset link", restoreError);
            }
            throw e;
        }

        try {
            claim.discard();
        } catch (RuntimeException discardError) {
            log.error("Failed to discard a used password reset link", discardError);
        }

        // The account was deleted since the link was sent
        if (user.isEmpty()) {
            throw ApiException.userInput(ErrorMessages.INVALID_RESET_LINK);
        }

        // And again once it has: a login that checked the old password while it was changing gets no lasting session
        sessions.revokeAll(userId);

        // Whoever locked the account out with wrong passwords no longer stops its owner from logging in
        String account = RateLimiter.accountKey(user.get().getEmail());
        rateLimiter.reset(RateLimit.LOGIN_FAILURES_PER_ACCOUNT.hit(account));
        rateLimiter.reset(RateLimit.LOGIN_FAILURES_PER_ACCOUNT_AND_IP.hit(account + ":" + session.clientAddress()));

        mailer.send(Mailer.Template.PASSWORD_CHANGED, user.get().getEmail(), Map.of("name", user.get().getName()));
        return true;
    }

    /** After forgotPassword has answered: failures are logged, never shown. */
    private void mailPasswordReset(String email) {
        Optional<User> user = findByEmail(email);
        if (user.isEmpty()) {
            return;
        }
        String resetUrl = passwordResets.create(user.get().getId());
        mailer.sendNow(Mailer.Template.PASSWORD_RESET, user.get().getEmail(), Map.of(
                "name", user.get().getName(),
                "resetUrl", resetUrl,
                "expiresInMinutes", PasswordResets.TTL.toMinutes()));
    }

    /** The account of an email, with its password hash (findFirst reads it from the database, not the cache). */
    private Optional<User> findByEmail(String email) {
        return GrpcCalls.ifFound(() -> usersService.findFirst(Queries.filter(Map.of("email", email))));
    }

    private void releaseQuietly(Hit... hits) {
        try {
            rateLimiter.release(hits);
        } catch (RuntimeException releaseError) {
            log.error("Failed to release a login reservation", releaseError);
        }
    }
}
