package com.example.intelligent_cv_matching_ai_agent.repository.candidate.learning;

import com.example.intelligent_cv_matching_ai_agent.repository.shared.SqlStore;
import java.util.*;
import org.springframework.stereotype.Repository;

/** SQL persistence operations used by AssessmentService. */
@Repository
public class AssessmentRepository {

    private final SqlStore db;

    public AssessmentRepository(
        SqlStore db) {
        this.db = db;
    }

    public Object json(
        Object value) {
        return db.json(value);
    }

    public Map<String, Object> getAssessmentSessionsById(
        Object... args) {
        return db.one("SELECT * FROM assessment_sessions WHERE id=? AND user_id=?", args);
    }

    public List<Map<String, Object>> listQuestionsForSession(
        UUID sessionId,
        boolean completed) {
        if (completed) {
            return db.list(
                "SELECT *, length(correct_option)>1 AS multiple_answers "
                    + "FROM assessment_questions WHERE session_id=? ORDER BY sequence_order",
                sessionId
            );
        }
        return db.list(
            ("SELECT id,session_id,sequence_order,part,question_text,options,"
                + "related_skill_name,cv_evidence,length(correct_option)>1 AS multiple_answers "
                + "FROM assessment_questions WHERE session_id=? ORDER " + "BY sequence_order"),
            sessionId
        );
    }

    public List<Map<String, Object>> listAssessmentAnswersBySessionId(
        Object... args) {
        return db.list(
            ("SELECT question_id,selected_option,answered_at FROM " + "assessment_answers WHERE session_id=?"),
            args
        );
    }

    public Map<String, Object> getMarketJobPostsById(
        Object... args) {
        return db.one(
            "SELECT * FROM market_job_posts WHERE id=? AND status='ACTIVE' "
                + "AND (valid_through IS NULL OR valid_through>now())",
            args
        );
    }

    public List<Map<String, Object>> listMarketJobSkills(
        UUID jobId) {
        return db.list(
            "SELECT skill_id,skill_name,normalized_skill,is_required FROM market_job_skills "
                + "WHERE market_job_id=? ORDER BY is_required DESC,normalized_skill",
            jobId
        );
    }

    public Optional<Map<String, Object>> findCandidateProfilesByUserId(
        Object... args) {
        return db.optional("SELECT target_job_title FROM candidate_profiles WHERE user_id=?", args);
    }

    public Optional<Map<String, Object>> findCandidateProfilesByUserId2(
        Object... args) {
        return db.optional("SELECT * FROM candidate_profiles WHERE user_id=?", args);
    }

    public Map<String, Object> getResumeForOwner(
        UUID id,
        UUID owner) {
        return db.one("SELECT * FROM resumes WHERE id=? AND user_id=?", id, owner);
    }

    public List<Map<String, Object>> listResumeSkills(
        UUID id) {
        return db.list(
            "SELECT s.name FROM resume_skills rs JOIN skills s ON s.id=rs.skill_id "
                + "WHERE rs.resume_id=? ORDER BY lower(s.name),s.id",
            id
        );
    }

    public List<Map<String, Object>> listActiveSkills() {
        return db.list("SELECT id,name FROM skills WHERE is_active ORDER BY lower(name),id LIMIT 5000");
    }

    public void retirePastedContext(
        UUID owner,
        UUID resume,
        String jdIdentity) {
        db.update(
            "UPDATE assessment_sessions SET is_current=false WHERE user_id=? AND market_job_id IS NULL "
                + "AND resume_id=? AND context_snapshot->>'jd_identity'=?",
            owner,
            resume,
            jdIdentity
        );
    }

    public int updateAssessmentSessionsByUserId(
        Object... args) {
        return db.update("UPDATE assessment_sessions SET is_current=false WHERE user_id=? AND market_job_id=?", args);
    }

    public UUID insertAssessmentSessions(
        Map<String, Object> fields) {
        return db.insert("assessment_sessions", fields);
    }

    public UUID insertAssessmentQuestions(
        Map<String, Object> fields) {
        return db.insert("assessment_questions", fields);
    }

    public void insertQuestionSkills(
        List<Map<String, Object>> mappings) {
        db.update(
            "INSERT INTO assessment_question_skills "
                + "(question_id,skill_id,skill_name,assessment_level,evidence_role,jd_evidence,cv_evidence) "
                + "SELECT question_id,skill_id,skill_name,assessment_level,evidence_role,jd_evidence,cv_evidence "
                + "FROM jsonb_to_recordset(?::jsonb) AS mapping(question_id uuid,skill_id uuid,skill_name text,"
                + "assessment_level smallint,evidence_role text,jd_evidence text,cv_evidence text)",
            db.json(mappings)
        );
    }

    public List<Map<String, Object>> assessmentEvidence(
        UUID sessionId) {
        return db.list(
            "SELECT m.skill_name,m.assessment_level,m.evidence_role,"
                + "(a.question_id IS NOT NULL) AS answered,coalesce(a.is_correct,false) AS correct "
                + "FROM assessment_questions q JOIN assessment_question_skills m ON m.question_id=q.id "
                + "LEFT JOIN assessment_answers a ON a.question_id=q.id AND a.session_id=q.session_id "
                + "WHERE q.session_id=?",
            sessionId
        );
    }

    public Map<String, Object> getAssessmentSessionsByIdForUpdate(
        Object... args) {
        return db.one("SELECT * FROM assessment_sessions WHERE id=? AND user_id=? FOR UPDATE", args);
    }

    public Map<String, Object> getAssessmentQuestionsById(
        Object... args) {
        return db.one(
            "SELECT id,length(correct_option)>1 AS multiple_answers FROM assessment_questions "
                + "WHERE id=? AND session_id=?",
            args
        );
    }

    public int updateAssessmentAnswers(
        Object... args) {
        return db.update(
            ("INSERT INTO assessment_answers(session_id,question_id,selected_option,"
                + "answered_at) VALUES(?,?,?,now()) ON CONFLICT(session_id,question_id) "
                + "DO UPDATE SET selected_option=EXCLUDED.selected_option," + "answered_at=now()"),
            args
        );
    }

    public int deleteAssessmentAnswer(
        UUID sessionId,
        UUID questionId) {
        return db.update("DELETE FROM assessment_answers WHERE session_id=? AND question_id=?", sessionId, questionId);
    }

    public Object countAssessmentQuestionsBySessionId(
        Object... args) {
        return db.scalar(
            ("SELECT count(*) FROM assessment_questions q LEFT JOIN "
                + "assessment_answers a ON a.question_id=q.id AND "
                + "a.session_id=q.session_id WHERE q.session_id=? AND a.id IS NULL"),
            args
        );
    }

    public int updateAssessmentAnswersByQuestionId(
        Object... args) {
        return db.update(
            ("UPDATE assessment_answers a SET " + "is_correct=(a.selected_option=q.correct_option) FROM "
                + "assessment_questions q WHERE a.question_id=q.id AND a.session_id=?"),
            args
        );
    }

    public List<Map<String, Object>> listAssessmentQuestionsByIsCorrect(
        Object... args) {
        return db.list(
            ("SELECT COALESCE(NULLIF(q.related_skill_name,''),'General') AS skill,"
                + "count(*) AS total,count(*) FILTER(WHERE a.is_correct) AS correct,"
                + "round(100.0*count(*) FILTER(WHERE a.is_correct)/count(*),2) AS score "
                + "FROM assessment_questions q LEFT JOIN assessment_answers a ON "
                + "a.question_id=q.id AND a.session_id=q.session_id WHERE q.session_id=? "
                + "GROUP BY COALESCE(NULLIF(q.related_skill_name,''),'General') ORDER BY " + "skill"),
            args
        );
    }

    public int updateAssessmentSessionsById(
        Object... args) {
        return db.update(
            ("UPDATE assessment_sessions SET status='completed',submitted_at=now()," + "skill_scores=? WHERE id=?"),
            args
        );
    }

    public List<Map<String, Object>> scoredQuestionsForProfile(
        UUID sessionId) {
        return db.list(
            "SELECT q.sequence_order,q.part,q.related_skill_name,q.related_skill_id,"
                + "COALESCE(a.is_correct,false) AS correct FROM assessment_questions q LEFT JOIN assessment_answers a"
                + " ON a.question_id=q.id AND a.session_id=q.session_id WHERE q.session_id=? ORDER BY q.sequence_order",
            sessionId
        );
    }

    public void updateConfirmedSkillScores(
        UUID sessionId,
        Object scores) {
        db.update("UPDATE assessment_sessions SET skill_scores=? WHERE id=?", scores, sessionId);
    }

    public UUID ensureProfileSkill(
        String name,
        String slug) {
        return db.optional("SELECT id FROM skills WHERE lower(name)=lower(?) ORDER BY is_active DESC,id LIMIT 1", name)
            .map(row -> (UUID) row.get("id")).orElseGet(
                () -> insertProfileSkill(name, slug)
                    .orElseGet(
                        () -> insertProfileSkill(
                            name,
                            "assessment-"
                                + com.example.intelligent_cv_matching_ai_agent.util.shared.FlowSupport.hash(name)
                        ).orElseThrow()
                    )
            );
    }

    private Optional<UUID> insertProfileSkill(
        String name,
        String slug) {
        return db.optional(
            "INSERT INTO skills(name,slug) VALUES (?,?) ON CONFLICT(slug) DO UPDATE SET name=skills.name"
                + " WHERE lower(skills.name)=lower(EXCLUDED.name) RETURNING id",
            name,
            slug
        ).map(row -> (UUID) row.get("id"));
    }

    public List<Map<String, Object>> profileSkillLevels(
        UUID owner) {
        return db.list(
            "SELECT s.id,s.name,p.proficiency_level FROM candidate_profile_skills p JOIN skills s ON s.id=p.skill_id"
                + " WHERE p.user_id=?",
            owner
        );
    }

    public int applyProfileSkillLevel(
        UUID owner,
        UUID skill,
        String level,
        int rank) {
        return db.update(
            "INSERT INTO candidate_profile_skills(user_id,skill_id,proficiency_level) VALUES (?,?,?)"
                + " ON CONFLICT(user_id,skill_id) DO UPDATE SET proficiency_level=EXCLUDED.proficiency_level"
                + " WHERE CASE upper(candidate_profile_skills.proficiency_level)"
                + " WHEN 'BEGINNER' THEN 1 WHEN 'INTERMEDIATE' THEN 2 WHEN 'ADVANCED' THEN 3 WHEN 'EXPERT' THEN 4"
                + " ELSE 0 END <= ?",
            owner,
            skill,
            level,
            rank
        );
    }

    public int updateRoadmapsByUserId(
        Object... args) {
        return db.update(
            ("UPDATE roadmaps SET is_outdated=true,updated_at=now() WHERE user_id=? "
                + "AND market_job_id IS NOT DISTINCT FROM CAST(? AS uuid)"),
            args
        );
    }

}
