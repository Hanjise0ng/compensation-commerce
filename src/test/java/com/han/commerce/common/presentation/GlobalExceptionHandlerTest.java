package com.han.commerce.common.presentation;

import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("도메인 예외는 오류 코드의 이름을 제목으로, 종류에 맞는 상태로 응답한다")
    void domainException() {
        ProblemDetail problem = handler.handleDomainException(new DomainException(ErrorCode.ORDER_NOT_FOUND));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("ORDER_NOT_FOUND");
        assertThat(problem.getDetail()).isEqualTo(ErrorCode.ORDER_NOT_FOUND.getMessage());
    }

    @Test
    @DisplayName("동시 수정 실패는 409와 CONCURRENT_MODIFICATION으로 응답한다")
    void concurrencyFailure() {
        ProblemDetail problem = handler.handleConcurrencyFailure(new ConcurrencyFailureException("lock timeout"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("CONCURRENT_MODIFICATION");
        assertThat(problem.getDetail()).isEqualTo(ErrorCode.CONCURRENT_MODIFICATION.getMessage());
    }

}