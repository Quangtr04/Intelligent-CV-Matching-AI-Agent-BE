package com.example.intelligent_cv_matching_ai_agent.resume;

import com.example.intelligent_cv_matching_ai_agent.util.candidate.resume.ResumeTemplateCareerMatch;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResumeTemplateCareerMatchTests {

    @Test
    void prefersTheSavedSpecialtyOverGeneralSoftwareAndOtherIndustries() {
        String title = "Senior Frontend Developer";
        int specialty = ResumeTemplateCareerMatch.score("Frontend Developer", "Frontend", title);
        int general = ResumeTemplateCareerMatch.score("CNTT", "Frontend", title);
        assertTrue(specialty > general && general > 0);
        assertEquals(0, ResumeTemplateCareerMatch.score("Java Backend Developer", "Frontend", title));
        assertEquals(0, ResumeTemplateCareerMatch.score("Engineer", "Frontend", title));
        assertEquals(0, ResumeTemplateCareerMatch.score("", "Frontend", title));
    }

    @Test
    void matchesAnyConfiguredIndustryAndUsesTheTitleWhenCategoryIsMissing() {
        assertTrue(ResumeTemplateCareerMatch.score("Marketing; Kế toán / Cơ khí", "Accounting", "Accountant") > 0);
        assertTrue(ResumeTemplateCareerMatch.score("Engineer", "", "Mechanical Engineer") > 0);
        assertEquals(0, ResumeTemplateCareerMatch.score("Engineer", "Backend", "Software Engineer"));
    }
}
