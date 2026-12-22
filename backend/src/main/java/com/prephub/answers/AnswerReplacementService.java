package com.prephub.answers;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * Replaces questions.answer_text with an AI model answer, but only on an explicit request,
 * and always keeps the previous answer in question_answer_history so it can be undone.
 */
@Service
public class AnswerReplacementService {

    public record ReplaceRequest(String answerText, String context, Long contextRefId) {}
    public record ReplaceResult(Long questionId, Long historyId, boolean changed) {}
    public record HistoryEntry(Long id, Long questionId, String previousAnswer, String newAnswer,
                               String source, String context, Long contextRefId,
                               Instant createdAt, Instant revertedAt) {}

    private static final int MAX_LEN = 20_000;
    private final JdbcTemplate jdbc;

    public AnswerReplacementService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public ReplaceResult replaceWithModelAnswer(long questionId, ReplaceRequest req) {
        String text = req == null || req.answerText() == null ? "" : req.answerText().trim();
        if (text.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Model answer is empty");
        if (text.length() > MAX_LEN) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Model answer is too long");

        String current = currentAnswer(questionId);
        String currentStatus = jdbc.queryForObject("SELECT answer_status FROM questions WHERE id = ?", String.class, questionId);
        if (text.equals(current == null ? null : current.trim())) {
            return new ReplaceResult(questionId, null, false);
        }

        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO question_answer_history (question_id, previous_answer, previous_status, new_answer, source, context, context_ref_id, created_at) " +
                "VALUES (?, ?, ?, ?, 'AI_MODEL_ANSWER', ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, questionId);
            ps.setString(2, current);
            ps.setString(3, currentStatus);
            ps.setString(4, text);
            ps.setString(5, req.context());
            if (req.contextRefId() == null) ps.setNull(6, java.sql.Types.BIGINT); else ps.setLong(6, req.contextRefId());
            ps.setTimestamp(7, Timestamp.from(Instant.now()));
            return ps;
        }, kh);

        // An AI answer is not something you have verified yourself, so it is stored as UNVERIFIED.
        jdbc.update("UPDATE questions SET answer_text = ?, answer_status = 'UNVERIFIED', updated_at = ? WHERE id = ?",
            text, Timestamp.from(Instant.now()), questionId);
        return new ReplaceResult(questionId, kh.getKey() == null ? null : kh.getKey().longValue(), true);
    }

    @Transactional
    public void revert(long questionId, long historyId) {
        List<HistoryEntry> rows = jdbc.query(
            "SELECT * FROM question_answer_history WHERE id = ? AND question_id = ?",
            (rs, i) -> map(rs), historyId, questionId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "History entry not found");
        HistoryEntry h = rows.get(0);
        if (h.revertedAt() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Already reverted");
        currentAnswer(questionId); // 404 if question deleted
        String prevStatus = jdbc.queryForObject("SELECT previous_status FROM question_answer_history WHERE id = ?", String.class, historyId);
        if (prevStatus == null) prevStatus = h.previousAnswer() == null ? "NONE" : "UNVERIFIED";
        jdbc.update("UPDATE questions SET answer_text = ?, answer_status = ?, updated_at = ? WHERE id = ?",
            h.previousAnswer(), prevStatus, Timestamp.from(Instant.now()), questionId);
        jdbc.update("UPDATE question_answer_history SET reverted_at = ? WHERE id = ?", Timestamp.from(Instant.now()), historyId);
    }

    public List<HistoryEntry> history(long questionId) {
        return jdbc.query("SELECT * FROM question_answer_history WHERE question_id = ? ORDER BY id DESC",
            (rs, i) -> map(rs), questionId);
    }

    private String currentAnswer(long questionId) {
        try {
            return jdbc.queryForObject("SELECT answer_text FROM questions WHERE id = ?", String.class, questionId);
        } catch (EmptyResultDataAccessException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Question " + questionId + " not found");
        }
    }

    private static HistoryEntry map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp c = rs.getTimestamp("created_at"), r = rs.getTimestamp("reverted_at");
        long ref = rs.getLong("context_ref_id");
        return new HistoryEntry(rs.getLong("id"), rs.getLong("question_id"), rs.getString("previous_answer"),
            rs.getString("new_answer"), rs.getString("source"), rs.getString("context"),
            rs.wasNull() ? null : ref, c == null ? null : c.toInstant(), r == null ? null : r.toInstant());
    }
}
