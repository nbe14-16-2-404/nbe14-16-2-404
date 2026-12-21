package com.back.global.globalExceptionHandler;

import com.back.global.exception.ServiceException;
import com.back.global.rsData.RsData;
import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Comparator;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.*;

@RestControllerAdvice
@RequiredArgsConstructor
@Slf4j
public class GlobalExceptionHandler {
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<RsData<Void>> handle(NoSuchElementException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "404-1",
                        "해당 데이터가 존재하지 않습니다."
                ),
                NOT_FOUND
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<RsData<Void>> handle(ConstraintViolationException ex) {
        String message = ex.getConstraintViolations()
                .stream()
                .map(violation -> {
                    String field = violation.getPropertyPath().toString().split("\\.", 2)[1];
                    String[] messageTemplateBits = violation.getMessageTemplate()
                            .split("\\.");
                    String code = messageTemplateBits[messageTemplateBits.length - 2];
                    String _message = violation.getMessage();

                    return "%s-%s-%s".formatted(field, code, _message);
                })
                .sorted(Comparator.comparing(String::toString))
                .collect(Collectors.joining("\n"));

        return new ResponseEntity<>(
                new RsData<>(
                        "400-1",
                        message
                ),
                BAD_REQUEST
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<RsData<Void>> handle(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult()
                .getAllErrors()
                .stream()
                .filter(error -> error instanceof FieldError)
                .map(error -> (FieldError) error)
                .map(error -> error.getField() + "-" + error.getCode() + "-" + error.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining("\n"));

        return new ResponseEntity<>(
                new RsData<>(
                        "400-1",
                        msg
                ),
                BAD_REQUEST
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<RsData<Void>> handle(HttpMessageNotReadableException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "400-1",
                        "요청 본문이 올바르지 않습니다."
                ),
                BAD_REQUEST
        );
    }

    // 쿼리 파라미터·경로 변수의 타입이 틀린 경우 (예: page=abc). 다른 400-1과 같은 "필드-코드-메시지" 형식으로 맞춘다.
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<RsData<Void>> handle(MethodArgumentTypeMismatchException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "400-1",
                        "%s-%s-%s".formatted(
                                ex.getName(),
                                "TypeMismatch",
                                "값의 형식이 올바르지 않습니다."
                        )
                ),
                BAD_REQUEST
        );
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<RsData<Void>> handle(MissingRequestHeaderException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "400-1",
                        "%s-%s-%s".formatted(
                                ex.getHeaderName(),
                                "NotBlank",
                                ex.getLocalizedMessage()
                        )
                ),
                BAD_REQUEST
        );
    }

    // 필수 쿼리 파라미터가 빠진 경우 (예: kw 없이 검색). 다른 400-1과 같은 "필드-코드-메시지" 형식으로 맞춘다.
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<RsData<Void>> handle(MissingServletRequestParameterException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "400-1",
                        "%s-%s-%s".formatted(
                                ex.getParameterName(),
                                "NotBlank",
                                "필수 값입니다."
                        )
                ),
                BAD_REQUEST
        );
    }

    // 경로는 있지만 메서드가 다른 경우 (예: PUT /api/v1/members/login)
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<RsData<Void>> handle(HttpRequestMethodNotSupportedException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "405-1",
                        "지원하지 않는 요청 방식입니다."
                ),
                METHOD_NOT_ALLOWED
        );
    }

    // 없는 경로. 404-1(데이터 없음)과 구분한다.
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<RsData<Void>> handle(NoResourceFoundException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "404-2",
                        "요청한 경로가 없습니다."
                ),
                NOT_FOUND
        );
    }

    @ExceptionHandler(ServiceException.class)
    @ResponseStatus(BAD_REQUEST)
    public ResponseEntity<RsData<Void>> handle(ServiceException ex) {
        RsData<Void> rsData = ex.getRsData();

        return new ResponseEntity<>(
                rsData,
                ResponseEntity
                        .status(rsData.statusCode())
                        .build()
                        .getStatusCode()
        );
    }

    // 컨트롤러·서비스 안에서 던져진 권한 예외 (메서드 보안의 AuthorizationDeniedException 포함).
    // 아래 전체 처리기에 잡혀 500-1이 되지 않도록, 필터에서 막힐 때와 같은 403-1로 응답한다.
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<RsData<Void>> handle(AccessDeniedException ex) {
        return new ResponseEntity<>(
                new RsData<>(
                        "403-1",
                        "권한이 없습니다."
                ),
                FORBIDDEN
        );
    }

    // 위에서 처리하지 못한 예외. 응답 형식을 RsData로 맞추고, 원인은 로그에만 남긴다.
    // 예외 메시지에는 SQL이나 내부 값이 담길 수 있어 응답에 넣지 않는다.
    @ExceptionHandler(Exception.class)
    public ResponseEntity<RsData<Void>> handle(Exception ex) {
        // 미디어 타입 오류(415) 같은 스프링 MVC의 요청 오류는 상태 코드를 그대로 살린다.
        // 5xx인 ErrorResponse(예: 비동기 요청 시간 초과 503)는 서버 쪽 문제라 일부러 아래 500-1로 묶는다.
        if (ex instanceof ErrorResponse errorResponse && errorResponse.getStatusCode().is4xxClientError()) {
            int status = errorResponse.getStatusCode().value();

            return new ResponseEntity<>(
                    new RsData<>(
                            "%d-1".formatted(status),
                            "요청을 처리할 수 없습니다."
                    ),
                    errorResponse.getStatusCode()
            );
        }

        log.error("처리하지 못한 예외", ex);

        return new ResponseEntity<>(
                new RsData<>(
                        "500-1",
                        "서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."
                ),
                INTERNAL_SERVER_ERROR
        );
    }
}
