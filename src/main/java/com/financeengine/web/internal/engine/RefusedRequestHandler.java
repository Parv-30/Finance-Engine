package com.financeengine.web.internal.engine;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Problem responses for requests refused before a controller is chosen, such as one with the wrong
 * method. Spring Boot adds its own handler for these only where there is no other of this type, and
 * {@link EngineExceptionHandler} is one, so the property is answered here.
 */
@RestControllerAdvice
@ConditionalOnBooleanProperty("spring.mvc.problemdetails.enabled")
class RefusedRequestHandler extends ResponseEntityExceptionHandler {
}
