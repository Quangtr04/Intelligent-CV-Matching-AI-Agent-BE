package com.example.intelligent_cv_matching_ai_agent.controller.admin.jobs;

import com.example.intelligent_cv_matching_ai_agent.security.shared.CurrentUser;
import com.example.intelligent_cv_matching_ai_agent.service.admin.jobs.SkillCatalogAdminService;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/jobs/skill-proficiency/catalog")
public class SkillCatalogAdminController {

    private final CurrentUser user;

    private final SkillCatalogAdminService service;

    public SkillCatalogAdminController(
        CurrentUser user,
        SkillCatalogAdminService service) {
        this.user = user;
        this.service = service;
    }

    @GetMapping
    public Map<String, Object> list(
        @RequestParam(defaultValue = "")
        String search) {
        user.requireRole("ADMIN");
        return service.list(search);
    }

    @GetMapping("/{id}")
    public Map<String, Object> editor(
        @PathVariable
        String id)
        throws IOException {
        user.requireRole("ADMIN");
        return service.editor(id);
    }

    @PutMapping("/skills/{id}")
    public void saveSkill(
        @PathVariable
        String id,
        @RequestBody
        Map<String, Object> input)
        throws IOException {
        user.requireRole("ADMIN");
        service.saveSkill(id, input, Boolean.TRUE.equals(input.get("delete")));
    }

    @PutMapping("/rubrics/{id}")
    public void saveRubric(
        @PathVariable
        String id,
        @RequestBody
        Map<String, Object> input)
        throws IOException {
        user.requireRole("ADMIN");
        service.saveRubric(id, input, Boolean.TRUE.equals(input.get("delete")));
    }
}
