package com.group11.qaryati.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validates strings contain no unexpected ISO control characters.
 */
public class NoControlCharsValidator implements ConstraintValidator<NoControlChars, String> {

    private boolean allowWhitespaceControls;

    @Override
    public void initialize(NoControlChars constraintAnnotation) {
        this.allowWhitespaceControls = constraintAnnotation.allowWhitespaceControls();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isISOControl(cp)) {
                if (allowWhitespaceControls && (cp == '\n' || cp == '\r' || cp == '\t')) {
                    continue;
                }
                return false;
            }
        }
        return true;
    }
}
