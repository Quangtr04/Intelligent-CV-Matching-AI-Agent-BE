package com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.repository.shared.SqlStore;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class ResumeGenerationRepository {

    private final SqlStore db;

    public ResumeGenerationRepository(
        SqlStore db) {
        this.db = db;
    }

    public Object json(
        Object value) {
        return db.json(value);
    }

    public UUID insert(
        Map<String, Object> row) {
        return db.insert("resume_generation_sessions", row);
    }

    public Optional<Map<String, Object>> cachedAnalysis(
        UUID owner,
        String key) {
        return db.optional(
            "SELECT analysis FROM resume_generation_sessions WHERE user_id=? AND analysis_key=? "
                + "ORDER BY created_at DESC LIMIT 1",
            owner,
            key
        );
    }

    public Map<String, Object> owned(
        UUID id,
        UUID owner,
        boolean lock) {
        return db.one(
            "SELECT * FROM resume_generation_sessions WHERE id=? AND user_id=?" + (lock ? " FOR UPDATE" : ""),
            id,
            owner
        );
    }

    public void selectTemplate(
        UUID id,
        UUID template) {
        db.update("UPDATE resume_generation_sessions SET template_id=?,updated_at=now() WHERE id=?", template, id);
    }

    public void generated(
        UUID id,
        UUID resume,
        String hash) {
        db.update(
            "UPDATE resume_generation_sessions SET resume_id=?,generation_hash=?,updated_at=now() WHERE id=?",
            resume,
            hash,
            id
        );
    }
}
