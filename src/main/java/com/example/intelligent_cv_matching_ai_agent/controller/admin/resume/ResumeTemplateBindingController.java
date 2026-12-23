package com.example.intelligent_cv_matching_ai_agent.controller.admin.resume;

import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import com.example.intelligent_cv_matching_ai_agent.service.shared.ai.AiService;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeTemplateBindings;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeTemplateBindings.Row;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeTemplateBindings.Suggestion;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ResumeTemplateBindingController {

    private final CurrentUser current;

    private final AiService ai;

    public ResumeTemplateBindingController(
        CurrentUser current,
        AiService ai) {
        this.current = current;
        this.ai = ai;
    }

    @PostMapping("/api/v1/admin/resume-templates/pptx-field-suggestions")
    public List<Suggestion> suggest(
        @RequestBody
        List<Row> rows) {
        return suggest(rows, false);
    }

    @PostMapping("/api/v1/admin/resume-templates/docx-field-suggestions")
    public List<Suggestion> suggestWord(
        @RequestBody
        List<Row> rows) {
        return suggest(rows, true);
    }

    private List<Suggestion> suggest(
        List<Row> rows,
        boolean word) {
        current.requireStaffOrOperationsRole();
        ResumeTemplateBindings.validateRows(rows);
        if (rows.isEmpty()) {
            return List.of();
        }
        var input = Map.<String, Object>of(
            "rows",
            rows,
            "field_keys",
            ResumeTemplateBindings.fieldKeys(),
            "document_format",
            word ? "docx" : "pptx"
        );
        var result = ai.generate(ResumeTemplateBindings.FEATURE, input);
        int limit = ResumeTemplateBindings.suggestionLimit(result.get("_max_suggestions"));
        return ResumeTemplateBindings.checkedSuggestions(rows, result.get("suggestions"), limit);
    }
}
