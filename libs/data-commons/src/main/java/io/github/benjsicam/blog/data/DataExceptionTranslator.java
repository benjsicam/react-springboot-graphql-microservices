package io.github.benjsicam.blog.data;

import java.sql.SQLException;

import io.github.benjsicam.blog.grpc.ErrorMessages;
import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.grpc.server.ExceptionTranslator;
import io.grpc.Status;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.StaleStateException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * The gRPC statuses of the database's errors, with messages of the service's own, since the database's name tables,
 * columns and values:
 * <ul>
 * <li>a duplicate is ALREADY_EXISTS, a missing related record FAILED_PRECONDITION, and any other value that a
 * constraint refuses INVALID_ARGUMENT;</li>
 * <li>a write that raced another (an optimistic lock, a serialization failure, a deadlock) is ABORTED, and can be
 * retried;</li>
 * <li>a database that cannot be reached, or answers too late, is UNAVAILABLE.</li>
 * </ul>
 * The SQL state is read from the cause, wherever it is: JPA wraps the driver's exceptions differently from Spring.
 */
public class DataExceptionTranslator implements ExceptionTranslator {

    private static final String UNIQUE_VIOLATION = "23505";

    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private static final String INTEGRITY_CONSTRAINT_VIOLATION = "23";

    private static final String SERIALIZATION_FAILURE = "40001";

    private static final String DEADLOCK_DETECTED = "40P01";

    private static final String CONNECTION_EXCEPTION = "08";

    private static final String QUERY_CANCELED = "57014";

    private static final String ADMIN_SHUTDOWN = "57P01";

    @Override
    public ServiceException translate(Throwable exception) {
        String state = sqlState(exception);
        if (state != null) {
            ServiceException translated = translate(state);
            if (translated != null) {
                return translated;
            }
        }

        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockException || cause instanceof StaleStateException
                    || cause instanceof ConcurrencyFailureException) {
                return new ServiceException(Status.Code.ABORTED, ErrorMessages.CONFLICTING_CHANGE);
            }
            if (cause instanceof DataAccessResourceFailureException
                    || cause instanceof TransientDataAccessResourceException
                    || cause instanceof QueryTimeoutException
                    || cause instanceof CannotCreateTransactionException) {
                return ServiceException.unavailable();
            }
        }
        return null;
    }

    private static ServiceException translate(String state) {
        if (state.equals(UNIQUE_VIOLATION)) {
            return new ServiceException(Status.Code.ALREADY_EXISTS, ErrorMessages.RECORD_EXISTS);
        }
        if (state.equals(FOREIGN_KEY_VIOLATION)) {
            return new ServiceException(Status.Code.FAILED_PRECONDITION, ErrorMessages.RELATED_RECORD_MISSING);
        }
        if (state.startsWith(INTEGRITY_CONSTRAINT_VIOLATION)) {
            return new ServiceException(Status.Code.INVALID_ARGUMENT, ErrorMessages.INVALID_DATA);
        }
        if (state.equals(SERIALIZATION_FAILURE) || state.equals(DEADLOCK_DETECTED)) {
            return new ServiceException(Status.Code.ABORTED, ErrorMessages.CONFLICTING_CHANGE);
        }
        if (state.startsWith(CONNECTION_EXCEPTION) || state.equals(QUERY_CANCELED) || state.equals(ADMIN_SHUTDOWN)) {
            return ServiceException.unavailable();
        }
        return null;
    }

    private static String sqlState(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlException && sqlException.getSQLState() != null) {
                return sqlException.getSQLState();
            }
        }
        return null;
    }
}
