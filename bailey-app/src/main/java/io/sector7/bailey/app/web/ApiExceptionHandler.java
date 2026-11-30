package io.sector7.bailey.app.web;

import io.sector7.bailey.core.port.OptimisticLockException;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.TransientException;
import io.sector7.bailey.core.port.ValidationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Erros no padrao RFC 9457 (ProblemDetail), ARCHITECTURE.md secao 9 - para
 * qualquer controller que venha a lancar os erros de bailey-core/port, nao
 * so MessagesController. Erros de framework (404, 405 etc.) ja saem como
 * ProblemDetail por conta de spring.mvc.problemdetails.enabled
 * (application.yml); nao precisam de handler aqui.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ValidationException.class)
    public ProblemDetail handleValidation(ValidationException e) {
        return problem(HttpStatus.BAD_REQUEST, "Requisicao invalida", e.getMessage());
    }

    @ExceptionHandler(OptimisticLockException.class)
    public ProblemDetail handleOptimisticLock(OptimisticLockException e) {
        return problem(HttpStatus.CONFLICT, "Conflito de concorrencia", e.getMessage());
    }

    @ExceptionHandler(TransientException.class)
    public ProblemDetail handleTransient(TransientException e) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Falha temporaria numa dependencia externa, tente novamente", e.getMessage());
    }

    @ExceptionHandler(PermanentException.class)
    public ProblemDetail handlePermanent(PermanentException e) {
        return problem(HttpStatus.BAD_GATEWAY, "Falha permanente numa dependencia externa", e.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle(title);
        problem.setDetail(detail);
        return problem;
    }
}
