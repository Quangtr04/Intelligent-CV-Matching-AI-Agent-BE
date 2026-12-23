package com.example.intelligent_cv_matching_ai_agent.util.candidate.resume;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ResumeTemplateCareerMatch {

    private static final Set<String> SOFTWARE_SPECIALTIES = Set.of("frontend", "backend", "fullstack", "mobile", "qa");

    private ResumeTemplateCareerMatch() {
    }

    public static int score(
        String careerPaths,
        String jobCategory,
        String jobTitle) {
        String savedCategory = canonical(jobCategory);
        String title = fold(jobTitle);
        String category = savedCategory.isEmpty() ? canonical(title) : savedCategory;
        int score = 0;
        for (String path : careerPaths.split("[,;/|·•\\r\\n]+")) {
            String label = fold(path);
            if (label.isEmpty()) {
                continue;
            }
            String industry = canonical(label);
            if (industry.equals(category)) {
                score = Math.max(score, contains(title, label) ? 4 : 3);
            } else if ("software".equals(industry) && SOFTWARE_SPECIALTIES.contains(category)) {
                score = Math.max(score, contains(title, label) ? 2 : 1);
            } else if (savedCategory.isEmpty() && contains(title, label)) {
                score = Math.max(score, 2);
            }
        }
        return score;
    }

    private static String canonical(
        String value) {
        String label = fold(value);
        if (hasLabel(label, List.of("front end", "frontend", "giao dien")))
            return "frontend";
        if (hasLabel(label, List.of("back end", "backend")))
            return "backend";
        if (hasLabel(label, List.of("full stack", "fullstack")))
            return "fullstack";
        if (hasLabel(label, List.of("mobile", "android", "ios", "lap trinh di dong")))
            return "mobile";
        if (hasLabel(label, List.of("qa", "qc", "tester", "kiem thu phan mem")))
            return "qa";
        if (hasLabel(label, List.of("software", "phan mem", "cntt", "cong nghe thong tin", "information technology"))
            || "it".equals(label))
            return "software";
        if (hasLabel(label, List.of("mechanical", "civil engineering", "co khi", "ky thuat", "construction"))
            || Set.of("engineer", "engineering").contains(label))
            return "engineering";
        if (hasLabel(label, List.of("accounting", "ke toan", "accountant")))
            return "accounting";
        return label;
    }

    private static boolean hasLabel(
        String value,
        List<String> labels) {
        return labels.stream().anyMatch(label -> contains(value, label));
    }

    private static boolean contains(
        String value,
        String label) {
        return (" " + value + " ").contains(" " + label + " ");
    }

    private static String fold(
        String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
            .replace('đ', 'd').replaceAll("[^a-z0-9]+", " ").strip();
    }
}
