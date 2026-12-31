import com.gallerymind.ai.ai.contextguard.PrivateFields;
import java.util.*;
public class FieldChecks {
    static int count;
    static void check(String text, String type, String secret) {
        Set<String> types = new HashSet<>();
        PrivateFields.detect(text, types);
        if (!types.contains(type) || PrivateFields.mask(text).contains(secret))
            throw new AssertionError("case " + count + ": " + type);
        count++;
    }
    public static void main(String[] args) {
        check("Email: demo+lab@school.example", "Email", "demo");
        check("student @ example .org", "Email", "student");
        check("Call +91 98765 43210", "Phone", "43210");
        check("Contact: 9876543210", "Phone", "9876543210");
        check("Tel: (202) 555-0123", "Phone", "0123");
        check("Tel: 044-23456789", "Phone", "23456789");
        check("PASSWORD: Demo 123!", "Password", "123!");
        check("pwd=abc", "Password", "abc");
        check("Pass word\nDemo42", "Password", "Demo42");
        check("Password •••••••", "Password", "•••");
        for (String safe : List.of("18 January 2027", "2026-12-31", "OTP 678901", "12:34:56", "987654321012", "Reset password instructions", "a@b", "9876543210123456")) {
            Set<String> types = new HashSet<>();
            PrivateFields.detect(safe, types);
            if (!types.isEmpty()) throw new AssertionError(safe);
            count++;
        }
        System.out.println(count + " field checks passed");
    }
}
