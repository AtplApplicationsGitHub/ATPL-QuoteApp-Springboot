package com.officekind.quotes.config;

import com.adventsys.platform.exception.GlobalExceptionHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Registers platform-core's {@code @RestControllerAdvice}, which {@code @SpringBootApplication}
 * does not find on its own.
 *
 * <p>Component scanning starts at {@code com.officekind.quotes}, so a handler living in
 * {@code com.adventsys.platform} is never a bean. The same import exists in crm-api, added there
 * after an unmapped web form answered a bare 403: without the advice, every exception falls
 * through to the servlet error dispatch, and the caller gets whatever that produces instead of the
 * 404, 409 or 400 the service meant.
 *
 * <p>{@code PlatformException} is the common supertype and carries its own status, so one handler
 * covers {@code ResourceNotFoundException}, {@code ConflictException},
 * {@code ValidationException} and the rest. It also catches {@code Exception}, which is what makes
 * it safe for the controllers here to stop catching anything themselves — the alternative to a
 * {@code catch (Exception)} per method is not an unhandled crash, it is one place that knows how
 * to answer.
 */
@Configuration
@Import(GlobalExceptionHandler.class)
public class ExceptionHandlingConfig {
}
