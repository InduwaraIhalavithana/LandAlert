package lk.warnings.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.sql.SQLException;

/** One error format (RFC 9457). The caller sees a short message, the log holds the detail. */
@RestControllerAdvice
class Errors extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(Errors.class);

    /** Oracle's message for a broken rule holds the values of the row, such as an email address, so only its number is logged. */
    @ExceptionHandler
    ProblemDetail brokenRule(DataIntegrityViolationException e) {
        LOG.error("The database refused a change: ORA-{}", e.getCause() instanceof SQLException sql ? sql.getErrorCode() : "?");
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "That could not be saved. Reload the page and try again.");
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ProblemDetail database(Exception e) {
        LOG.error("Database call failed", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "The database is not answering. Try again soon.");
    }

    @ExceptionHandler
    ProblemDetail anythingElse(Exception e) {
        LOG.error("Request failed", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on the server.");
    }
}
