package com.group11.qaryati.auth;

import java.nio.charset.StandardCharsets;
import java.nio.CharBuffer;
import java.util.Arrays;
import com.group11.qaryati.common.exception.ValidationException;

final class PasswordPolicy {
    private PasswordPolicy() { }

    static void validate(CharSequence password) {
        if (password == null || password.length() < 12 || password.codePoints().allMatch(Character::isWhitespace)
                || utf8Length(password) > 72) {
            throw new ValidationException(
                    "Password must have at least 12 characters and at most 72 UTF-8 bytes");
        }
    }

    private static int utf8Length(CharSequence password) {
        var bytes=StandardCharsets.UTF_8.encode(CharBuffer.wrap(password));
        try { return bytes.remaining(); }
        finally { if(bytes.hasArray()) Arrays.fill(bytes.array(),(byte)0); }
    }
}
