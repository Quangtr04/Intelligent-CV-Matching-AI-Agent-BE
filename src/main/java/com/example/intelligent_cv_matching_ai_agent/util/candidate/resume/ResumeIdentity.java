package com.example.intelligent_cv_matching_ai_agent.util.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class ResumeIdentity {

    private static final List<String> FIELDS = List.of("full_name", "dob", "phone", "email");

    private static final List<String> LABELS_VI = List.of("Họ và tên", "Ngày sinh", "Số điện thoại", "Email");

    private static final List<String> LABELS_EN = List.of("Full name", "Date of birth", "Phone number", "Email");

    private ResumeIdentity() {
    }

    public static void fromProfile(
        Map<String, Object> destination,
        Map<String, Object> profile,
        String language,
        boolean verifyUpload) {
        boolean vi = "vi".equals(language);
        List<String> labels = vi ? LABELS_VI : LABELS_EN;
        List<String> issues = new ArrayList<>();
        Map<String, Object> identity = new LinkedHashMap<>();
        for (int i = 0; i < FIELDS.size(); i++) {
            String field = FIELDS.get(i);
            String expected = Objects.toString(profile.get("dob".equals(field) ? "date_of_birth" : field), "");
            String extracted = value(destination, field);
            String issue = null;
            if (expected.isBlank()) {
                issue = vi ? "chưa có trong hồ sơ cá nhân." : "missing from your personal profile.";
            } else if (verifyUpload && extracted.isBlank()) {
                issue = vi ? "không đọc được từ tệp CV." : "could not be read from the CV file.";
            } else if (verifyUpload && !normalize(field, expected).equals(normalize(field, extracted))) {
                issue = vi ? "không khớp với hồ sơ cá nhân." : "does not match your personal profile.";
            }
            if (issue != null) {
                issues.add(labels.get(i) + ": " + issue);
            }
            identity.put(field, expected);
        }
        if (!issues.isEmpty()) {
            throw ApiException.badRequest(String.join("\n", issues));
        }
        copy(destination, identity);
    }

    public static void preserve(
        Map<String, Object> destination,
        Map<String, Object> previous) {
        Map<String, Object> identity = new LinkedHashMap<>();
        for (String field : FIELDS) {
            identity.put(field, value(previous, field));
        }
        copy(destination, identity);
    }

    public static void populateAvailable(
        Map<String, Object> destination,
        Map<String, Object> profile) {
        Map<String, Object> identity = new LinkedHashMap<>(profile);
        identity.put("dob", Objects.toString(profile.get("date_of_birth"), ""));
        copy(destination, identity);
    }

    private static String value(
        Map<String, Object> document,
        String field) {
        Object value = "dob".equals(field) && document.get("frontend_fields") instanceof Map<?, ?> fields
            ? fields.get(field)
            : document.get(field);
        return value instanceof String text ? text : "";
    }

    private static void copy(
        Map<String, Object> destination,
        Map<String, Object> identity) {
        for (String field : List.of("full_name", "phone", "email")) {
            set(destination, field, identity.get(field));
        }
        if (!Objects.toString(identity.get("dob"), "").isBlank() || destination.containsKey("frontend_fields")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> fields =
                (Map<String, Object>) destination.computeIfAbsent("frontend_fields", ignored -> new LinkedHashMap<>());
            set(fields, "dob", identity.get("dob"));
        }
    }

    private static void set(
        Map<String, Object> destination,
        String field,
        Object value) {
        if (Objects.toString(value, "").isBlank()) {
            destination.remove(field);
        } else {
            destination.put(field, value);
        }
    }

    private static String normalize(
        String field,
        String value) {
        String text = Normalizer.normalize(value, Normalizer.Form.NFC).strip().toLowerCase(Locale.ROOT);
        if ("phone".equals(field)) {
            String digits = text.replaceAll("\\D", "");
            if (digits.startsWith("00")) {
                digits = digits.substring(2);
            }
            return digits.matches("84[1-9]\\d{8,9}") && !text.matches("^0(?!0).*") ? "0" + digits.substring(2) : digits;
        }
        return text.replaceAll("(?U)\\s+", " ");
    }
}
