package com.matchanalyzer.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Converte excecoes de validacao de entrada em respostas JSON (ProblemDetail) legiveis para o front-end.
 * Falhas de APIs externas/IA sao absorvidas pelo Modo de Contingencia na camada de Service/Client
 * e nunca geram HTTP 502/503.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** Entrada invalida (nick mal formatado, imagem vazia/formato nao suportado) -> 400. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    /** Campo "image" ausente no multipart -> 400. */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ProblemDetail handleMissingPart(MissingServletRequestPartException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Campo obrigatorio ausente: '" + e.getRequestPartName() + "'.");
    }

    /** Imagem maior que spring.servlet.multipart.max-file-size -> 413. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail handleTooLarge(MaxUploadSizeExceededException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE,
                "Imagem muito grande. O limite e de 10 MB.");
    }
}
