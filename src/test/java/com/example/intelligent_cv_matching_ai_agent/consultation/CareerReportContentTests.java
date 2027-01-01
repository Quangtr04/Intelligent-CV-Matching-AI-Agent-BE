package com.example.intelligent_cv_matching_ai_agent.consultation;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.util.consultant.consultation.CareerReportContent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CareerReportContentTests {

    @Test
    void acceptsIncompleteDraftAndRejectsIncompletePublication() {
        Map<String, Object> input = Map.of("positions", List.of(Map.of()));
        assertEquals(input, CareerReportContent.normalize(input, false));
        assertThrows(ApiException.class, () -> CareerReportContent.normalize(input, true));
    }

    @Test
    void validatesOptionalRangesAndAddsSalaryDefaultsOnlyWhenSalaryExists() {
        var noSalary = CareerReportContent.normalize(Map.of("positions", List.of(Map.of("title", "Developer"))), false);
        assertEquals(List.of(Map.of("title", "Developer")), noSalary.get("positions"));

        var salary =
            CareerReportContent.normalize(Map.of("positions", List.of(Map.of("salary", Map.of("target", 200)))), false);
        assertEquals(
            List.of(
                Map.of(
                    "salary",
                    Map.of("target", new java.math.BigDecimal("200"), "currency", "VND", "period", "MONTH")
                )
            ),
            salary.get("positions")
        );
        assertThrows(
            ApiException.class,
            () -> CareerReportContent
                .normalize(Map.of("positions", List.of(Map.of("salary", Map.of("min", 300, "max", 200)))), false)
        );
        assertThrows(
            ApiException.class,
            () -> CareerReportContent.normalize(Map.of("positions", List.of(Map.of("fitPercent", 101))), false)
        );
    }

    @Test
    void distinguishesInsufficientEvidenceAndBelowTarget() {
        var input = Map.<String, Object>of(
            "overview",
            Map.of("summary", "Summary"),
            "conclusion",
            Map.of("direction", "Direction"),
            "skillGaps",
            List.of(
                Map.of("name", "Java", "assessment", "BELOW_TARGET", "current", "Basic"),
                Map.of("name", "SQL", "assessment", "INSUFFICIENT_DATA")
            )
        );
        assertEquals(input, CareerReportContent.normalize(input, true));
    }
}
