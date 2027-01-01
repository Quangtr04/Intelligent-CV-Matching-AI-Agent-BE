package com.example.intelligent_cv_matching_ai_agent.repository.consultant.consultation;

import com.example.intelligent_cv_matching_ai_agent.exception.shared.ApiException;
import com.example.intelligent_cv_matching_ai_agent.repository.shared.SqlStore;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Repository;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.fields;

@Repository
public class ConsultationAdviceRepository {

    private final SqlStore db;

    public ConsultationAdviceRepository(
        SqlStore db) {
        this.db = db;
    }

    public Map<String, Object> context(
        UUID threadId,
        UUID viewerId,
        boolean writing) {
        String lock = writing ? " FOR NO KEY UPDATE OF t NOWAIT" : " FOR SHARE OF t";
        try {
            return db.one("""
                SELECT t.id,t.candidate_user_id,t.consultant_user_id,t.request_type,t.status,t.resume_id,t.job_id,
                       b.status AS booking_status,b.credit_refunded,b.starts_at,t.closed_at,
                       viewer.full_name AS viewer_name
                FROM consultation_threads t
                JOIN users viewer ON viewer.id=? AND viewer.status='ACTIVE'
                JOIN users candidate ON candidate.id=t.candidate_user_id AND candidate.status='ACTIVE'
                LEFT JOIN consultation_bookings b ON b.thread_id=t.id
                WHERE t.id=? AND (
                    (viewer.role='CANDIDATE' AND viewer.id=t.candidate_user_id)
                    OR (viewer.role='CAREER_CONSULTANT' AND viewer.id=t.consultant_user_id)
                )
                """ + lock, viewerId, threadId);
        } catch (DataAccessException failure) {
            if (failure instanceof org.springframework.dao.CannotAcquireLockException
                || failure.getMostSpecificCause() instanceof java.sql.SQLException sql
                    && "55P03".equals(sql.getSQLState())) {
                throw ApiException.conflict("Consultation is being updated; retry shortly");
            }
            throw failure;
        }
    }

    public Optional<Map<String, Object>> advice(
        UUID threadId) {
        return db.optional("""
            SELECT report.*,author.full_name AS consultant_name,publisher.full_name AS career_publisher_name
            FROM consultation_advice_reports report
            JOIN users author ON author.id=report.consultant_user_id
            LEFT JOIN users publisher ON publisher.id=report.career_published_by
            WHERE report.thread_id=?
            """, threadId);
    }

    public Map<String, Object> saveAdvice(
        UUID threadId,
        UUID candidateId,
        UUID consultantId,
        UUID resumeId,
        UUID jobId,
        String status,
        Map<String, Object> advice,
        long expectedVersion) {
        return db.optional("""
            INSERT INTO consultation_advice_reports
                (thread_id,candidate_user_id,consultant_user_id,resume_id,market_job_id,status,advice_json,published_at)
            VALUES (?,?,?,?,?,?,?,CASE WHEN ?='PUBLISHED' THEN now() ELSE NULL END)
            ON CONFLICT(thread_id) DO UPDATE SET
                consultant_user_id=EXCLUDED.consultant_user_id,resume_id=EXCLUDED.resume_id,
                market_job_id=EXCLUDED.market_job_id,status=EXCLUDED.status,advice_json=EXCLUDED.advice_json,
                version=consultation_advice_reports.version+1,updated_at=now(),
                published_at=CASE WHEN EXCLUDED.status='PUBLISHED'
                    THEN COALESCE(consultation_advice_reports.published_at,now()) ELSE NULL END
            WHERE consultation_advice_reports.version=?
              AND consultation_advice_reports.candidate_user_id=EXCLUDED.candidate_user_id
            RETURNING *
            """, threadId, candidateId, consultantId, resumeId, jobId, status, db.json(advice), status, expectedVersion)
            .orElseThrow(() -> ApiException.conflict("Advice changed; reload the report before saving"));
    }

    public List<Map<String, Object>> careerSkillReferences(
        UUID candidateId) {
        return db.list("""
            SELECT score->>'skill' AS name, score->>'assessed_level' AS assessed_level
            FROM (
                SELECT skill_scores
                FROM assessment_sessions
                WHERE user_id=? AND status='completed' AND jsonb_typeof(skill_scores)='array'
                ORDER BY submitted_at DESC NULLS LAST, id
                LIMIT 1
            ) latest
            CROSS JOIN LATERAL jsonb_array_elements(latest.skill_scores) AS score
            WHERE nullif(btrim(score->>'skill'),'') IS NOT NULL
            LIMIT 50
            """, candidateId);
    }

    public Map<String, Object> saveCareerReport(
        UUID threadId,
        UUID candidateId,
        UUID consultantId,
        String status,
        Map<String, Object> draft,
        Map<String, Object> publication,
        long expectedVersion) {
        return db.optional(
            """
            INSERT INTO consultation_advice_reports
                (thread_id,candidate_user_id,consultant_user_id,status,advice_json,
                 career_status,career_draft,career_publication,career_version,career_created_at,
                 career_updated_at,career_updated_by,career_published_at,career_published_by,career_published_version)
            VALUES (?,?,?,'DRAFT','{}'::jsonb,?,?,?,1,now(),now(),?,
                    CASE WHEN ?='PUBLISHED' THEN now() END,
                    CASE WHEN ?='PUBLISHED' THEN ?::uuid END,
                    CASE WHEN ?='PUBLISHED' THEN 1 END)
            ON CONFLICT(thread_id) DO UPDATE SET
                career_status=CASE WHEN EXCLUDED.career_status='DRAFT'
                    THEN COALESCE(consultation_advice_reports.career_status,'DRAFT') ELSE EXCLUDED.career_status END,
                career_draft=COALESCE(EXCLUDED.career_draft,consultation_advice_reports.career_draft),
                career_publication=COALESCE(EXCLUDED.career_publication,consultation_advice_reports.career_publication),
                career_version=consultation_advice_reports.career_version+1,
                career_created_at=COALESCE(consultation_advice_reports.career_created_at,now()),
                career_updated_at=now(),career_updated_by=EXCLUDED.career_updated_by,
                career_published_at=COALESCE(EXCLUDED.career_published_at,consultation_advice_reports.career_published_at),
                career_published_by=COALESCE(EXCLUDED.career_published_by,consultation_advice_reports.career_published_by),
                career_published_version=CASE WHEN EXCLUDED.career_status='PUBLISHED'
                    THEN consultation_advice_reports.career_version+1
                    ELSE consultation_advice_reports.career_published_version END
            WHERE consultation_advice_reports.career_version=?
              AND consultation_advice_reports.candidate_user_id=EXCLUDED.candidate_user_id
            RETURNING *
            """,
            threadId,
            candidateId,
            consultantId,
            status,
            draft == null ? null : db.json(draft),
            publication == null ? null : db.json(publication),
            consultantId,
            status,
            status,
            consultantId,
            status,
            expectedVersion
        ).orElseThrow(() -> ApiException.conflict("Report changed; reload it before saving"));
    }

    public Optional<Map<String, Object>> privateNotes(
        UUID threadId,
        UUID consultantId) {
        return db.optional(
            "SELECT * FROM consultation_private_notes WHERE thread_id=? AND consultant_user_id=?",
            threadId,
            consultantId
        );
    }

    public Map<String, Object> savePrivateNotes(
        UUID threadId,
        UUID consultantId,
        String notes,
        Map<String, Object> rubric,
        long expectedVersion) {
        return db.optional("""
            INSERT INTO consultation_private_notes(thread_id,consultant_user_id,notes,rubric_json)
            VALUES (?,?,?,?)
            ON CONFLICT(thread_id,consultant_user_id) DO UPDATE SET
                notes=EXCLUDED.notes,rubric_json=EXCLUDED.rubric_json,
                version=consultation_private_notes.version+1,updated_at=now()
            WHERE consultation_private_notes.version=?
            RETURNING *
            """, threadId, consultantId, notes, db.json(rubric), expectedVersion)
            .orElseThrow(() -> ApiException.conflict("Private notes changed; reload them before saving"));
    }

    public void publishedNotification(
        UUID threadId,
        UUID candidateId) {
        db.insert(
            "notifications",
            fields(
                "user_id",
                candidateId,
                "type",
                "CONSULTATION_ADVICE_PUBLISHED",
                "title",
                "Báo cáo tư vấn của bạn đã được cập nhật",
                "content",
                "Xem báo cáo mới nhất trong chi tiết buổi tư vấn của bạn.",
                "reference_type",
                "CONSULTATION",
                "reference_id",
                threadId
            )
        );
    }

    public void audit(
        UUID threadId,
        UUID actor,
        String action,
        long version) {
        db.insert(
            "audit_logs",
            fields(
                "actor_user_id",
                actor,
                "action",
                action,
                "entity_type",
                "consultation_threads",
                "entity_id",
                threadId,
                "new_value",
                db.json(fields("version", version))
            )
        );
    }
}
