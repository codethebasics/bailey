package io.sector7.bailey.app.web;

import io.sector7.bailey.core.port.OptimisticLockException;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.TransientException;
import io.sector7.bailey.core.port.ValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mapeamento dos erros do core (bailey-core/port) para RFC 9457
 * (ARCHITECTURE.md secao 9) - um por tipo de falha, para qualquer
 * controller que venha a lanca-los, nao so MessagesController.
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void validationExceptionBecomesBadRequest() {
        ProblemDetail problem = handler.handleValidation(new ValidationException("campo obrigatorio ausente"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("campo obrigatorio ausente");
    }

    @Test
    void optimisticLockExceptionBecomesConflict() {
        ProblemDetail problem = handler.handleOptimisticLock(new OptimisticLockException("versao desatualizada"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getDetail()).isEqualTo("versao desatualizada");
    }

    @Test
    void transientExceptionBecomesServiceUnavailable() {
        ProblemDetail problem = handler.handleTransient(new TransientException("timeout no provedor de IA"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getDetail()).isEqualTo("timeout no provedor de IA");
    }

    @Test
    void permanentExceptionBecomesBadGateway() {
        ProblemDetail problem = handler.handlePermanent(new PermanentException("credencial do provedor invalida"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY.value());
        assertThat(problem.getDetail()).isEqualTo("credencial do provedor invalida");
    }
}
