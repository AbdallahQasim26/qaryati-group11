package com.group11.qaryati.common.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * Rejects ISO control characters (NUL, escape sequences, non-whitespace C0/C1 control codes)
 * from user-submitted text payloads.
 */
@Documented
@Constraint(validatedBy = NoControlCharsValidator.class)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface NoControlChars {
    String message() default "must not contain control characters";
    boolean allowWhitespaceControls() default true;
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
