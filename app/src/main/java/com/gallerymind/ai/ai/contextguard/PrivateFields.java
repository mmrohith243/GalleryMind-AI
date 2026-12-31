package com.gallerymind.ai.ai.contextguard;

import java.util.regex.Pattern;
import java.util.Set;

/** Matches OCR text locally. Never log candidate values. */
public final class PrivateFields {
    private PrivateFields() {}
    private static final Pattern EMAIL = Pattern.compile(
        "(?i)(?<![\\w.+-])[\\w%+-]+(?:\\.[\\w%+-]+)*[ \\t]*@[ \\t]*[\\w-]+(?:[ \\t]*\\.[ \\t]*[\\w-]+)*[ \\t]*\\.[a-z]{2,63}\\b");
    private static final Pattern PHONE = Pattern.compile(
        "(?<![\\w+])(?:\\+\\d(?:[ ().-]*\\d){7,14}|(?:0[ -]?|91[ -]?)?[6-9](?:[ .-]?\\d){9}|\\(?\\d{3}\\)?[ .-]\\d{3}[ .-]\\d{4}|0\\d{2,4}[ -]\\d{6,8})(?!\\w)");
    private static final Pattern PASSWORD = Pattern.compile(
        "(?i)\\b(?:pass[ -]?word|passwd|pwd|passphrase)\\b(?:[ \\t]*(?:[:=：-]|\\bis\\b)[ \\t]*(?:\\n[ \\t]*)?|[ \\t]*\\n[ \\t]*|[ \\t]+(?=[^\\s]*[\\d*•!@#$%]))[^\\r\\n]+");
    public static void detect(String text, Set<String> types) {
        if (EMAIL.matcher(text).find()) types.add("Email");
        if (PHONE.matcher(text).find()) types.add("Phone");
        if (PASSWORD.matcher(text).find()) types.add("Password");
    }
    public static String mask(String text) {
        String safe = PASSWORD.matcher(text).replaceAll("[password hidden]");
        safe = EMAIL.matcher(safe).replaceAll("[email hidden]");
        return PHONE.matcher(safe).replaceAll("[phone hidden]");
    }
}
