package com.example.intelligent_cv_matching_ai_agent.repository.candidate.resume;

import com.example.intelligent_cv_matching_ai_agent.repository.shared.SqlStore;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class ResumeWordDocumentRepository {

    private final SqlStore db;

    public ResumeWordDocumentRepository(
        SqlStore db) {
        this.db = db;
    }

    public Optional<byte[]> template(
        UUID id) {
        return db.optional("SELECT content FROM resume_template_word_documents WHERE template_id=?", id)
            .map(row -> (byte[]) row.get("content"));
    }

    public Optional<byte[]> resume(
        UUID id,
        UUID template) {
        return db.optional(
            "SELECT content FROM resume_word_documents WHERE resume_id=? AND template_id IS NOT DISTINCT FROM ?",
            id,
            template
        ).map(row -> (byte[]) row.get("content"));
    }

    public void save(
        UUID id,
        UUID template,
        byte[] bytes) {
        db.update("""
            INSERT INTO resume_word_documents(resume_id,template_id,content) VALUES (?,?,?)
            ON CONFLICT (resume_id) DO UPDATE SET template_id=excluded.template_id,content=excluded.content
            """, id, template, bytes);
    }
}
