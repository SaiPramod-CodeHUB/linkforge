package dev.linkforge.shortener.api;

import dev.linkforge.shortener.link.LinkExpiredException;
import dev.linkforge.shortener.link.LinkNotFoundException;
import dev.linkforge.shortener.link.RejectedExpiryException;
import dev.linkforge.shortener.link.RejectedUrlException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps domain failures to RFC 9457 problem responses. Unexpected errors stay generic. */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(LinkNotFoundException.class)
    ProblemDetail notFound(LinkNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    /** 410, not 404: the caller was given this link, so saying it has ended is useful and safe. */
    @ExceptionHandler(LinkExpiredException.class)
    ProblemDetail expired(LinkExpiredException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.GONE, e.getMessage());
    }

    @ExceptionHandler({RejectedUrlException.class, RejectedExpiryException.class})
    ProblemDetail rejected(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadable(HttpMessageNotReadableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "request body is not valid JSON");
    }
}
