package com.example.intelligent_cv_matching_ai_agent.dto.request.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePowerPoint.AddedField;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePowerPoint.FrameChange;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumePowerPoint.FieldInsertion;
import java.util.List;

public record ResumePowerPointEditRequest(
    List<List<List<String>>> text,
    List<AddedField> additions,
    List<FrameChange> moves,
    FieldInsertion insertion
) {
}
