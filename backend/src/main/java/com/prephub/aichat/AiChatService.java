package com.prephub.aichat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
public class AiChatService {

    public record Topic(Long id, String name) {}
    public record Conversation(Long id, Long topicId, String topicName, String focus, String depth, String title,
                               Instant createdAt, Instant updatedAt, Integer messageCount) {}
    public record Message(Long id, Long conversationId, String role, String content, Instant createdAt) {}
    public record ConversationDetail(Conversation conversation, List<Message> messages) {}
    public record StartRequest(Long topicId, String topicName, String focus, String depth) {}
    public record UpdateRequest(String title, String depth, String focus) {}
    public record SendRequest(String content) {}
    public record SendResult(Message userMessage, Message assistantMessage) {}
    public record Status(boolean available, String model) {}

    static final Set<String> DEPTHS = Set.of("STANDARD", "DEEP_DIVE", "INTERVIEW");
    private static final int HISTORY_MESSAGES = 24;
    private static final int MAX_USER_CHARS = 8000;

    private final JdbcTemplate jdbc;
    private final OpenAiChatClient ai;
    private final String learnerProfile;

    public AiChatService(JdbcTemplate jdbc, OpenAiChatClient ai,
                         @Value("${prephub.ai.chat.learner-profile:a backend engineer with about five years of Java and Spring Boot experience preparing for senior-level interviews}") String learnerProfile) {
        this.jdbc = jdbc;
        this.ai = ai;
        this.learnerProfile = learnerProfile;
    }

    public Status status() { return new Status(ai.available(), ai.model()); }

    /** Reads your existing topics table (id, name). */
    public List<Topic> topics() {
        return jdbc.query("SELECT id, name FROM topics ORDER BY name", (rs, i) -> new Topic(rs.getLong("id"), rs.getString("name")));
    }

    public List<Conversation> conversations(Long topicId, String topicName) {
        String base = "SELECT c.*, (SELECT COUNT(*) FROM ai_chat_messages m WHERE m.conversation_id = c.id) msg_count FROM ai_chat_conversations c ";
        if (topicId != null) return jdbc.query(base + "WHERE c.topic_id = ? ORDER BY c.updated_at DESC", CONV, topicId);
        if (topicName != null && !topicName.isBlank())
            return jdbc.query(base + "WHERE c.topic_id IS NULL AND LOWER(c.topic_name) = LOWER(?) ORDER BY c.updated_at DESC", CONV, topicName.trim());
        return jdbc.query(base + "ORDER BY c.updated_at DESC LIMIT 50", CONV);
    }

    public Conversation start(StartRequest r) {
        String topicName = r.topicName();
        if (r.topicId() != null) {
            List<String> n = jdbc.queryForList("SELECT name FROM topics WHERE id = ?", String.class, r.topicId());
            if (n.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Topic not found");
            topicName = n.get(0);
        }
        if (topicName == null || topicName.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a topic first");
        topicName = cut(topicName.trim(), 120);
        String depth = depth(r.depth());
        String focus = r.focus() == null || r.focus().isBlank() ? null : cut(r.focus().trim(), 300);
        final String tn = topicName;
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO ai_chat_conversations (topic_id, topic_name, focus, depth, title, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS);
            if (r.topicId() == null) ps.setNull(1, Types.BIGINT); else ps.setLong(1, r.topicId());
            ps.setString(2, tn); ps.setString(3, focus); ps.setString(4, depth);
            ps.setString(5, focus == null ? "New conversation" : TopicTutorPrompt.title(focus));
            Timestamp now = Timestamp.from(Instant.now());
            ps.setTimestamp(6, now); ps.setTimestamp(7, now);
            return ps;
        }, kh);
        return conversation(Objects.requireNonNull(kh.getKey()).longValue());
    }

    public ConversationDetail detail(long id) {
        return new ConversationDetail(conversation(id), messages(id));
    }

    public Conversation update(long id, UpdateRequest r) {
        Conversation c = conversation(id);
        jdbc.update("UPDATE ai_chat_conversations SET title = ?, depth = ?, focus = ? WHERE id = ?",
            r.title() == null || r.title().isBlank() ? c.title() : cut(r.title().trim(), 200),
            r.depth() == null ? c.depth() : depth(r.depth()),
            r.focus() == null ? c.focus() : (r.focus().isBlank() ? null : cut(r.focus().trim(), 300)), id);
        return conversation(id);
    }

    public void delete(long id) {
        jdbc.update("DELETE FROM ai_chat_messages WHERE conversation_id = ?", id);
        jdbc.update("DELETE FROM ai_chat_conversations WHERE id = ?", id);
    }

    /**
     * Saves the user message, asks the model with the last N messages as context, saves the reply.
     * Not @Transactional on purpose: we do not hold a DB transaction open during a long AI call.
     * If the AI call fails, the user message is removed so a retry does not duplicate it.
     */
    public SendResult send(long id, SendRequest r) {
        Conversation c = conversation(id);
        String content = r == null || r.content() == null ? "" : r.content().trim();
        if (content.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message is empty");
        if (content.length() > MAX_USER_CHARS) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message is too long (max " + MAX_USER_CHARS + " chars)");
        ai.ensureAvailable();

        boolean first = jdbc.queryForObject("SELECT COUNT(*) FROM ai_chat_messages WHERE conversation_id = ?", Integer.class, id) == 0;
        long userId = insertMessage(id, "user", content);
        String reply;
        try {
            List<OpenAiChatClient.Msg> prompt = new ArrayList<>();
            prompt.add(new OpenAiChatClient.Msg("system", TopicTutorPrompt.system(c.topicName(), c.focus(), c.depth(), learnerProfile)));
            List<Message> recent = jdbc.query("SELECT * FROM (SELECT * FROM ai_chat_messages WHERE conversation_id = ? ORDER BY id DESC LIMIT ?) t ORDER BY id",
                MSG, id, HISTORY_MESSAGES);
            for (Message m : recent) prompt.add(new OpenAiChatClient.Msg(m.role(), m.content()));
            double temp = "INTERVIEW".equals(c.depth()) ? 0.5 : 0.3;
            reply = ai.complete(prompt, temp, TopicTutorPrompt.maxTokens(c.depth()));
        } catch (RuntimeException e) {
            jdbc.update("DELETE FROM ai_chat_messages WHERE id = ?", userId);
            throw e;
        }
        long botId = insertMessage(id, "assistant", reply);
        if (first && (c.focus() == null || "New conversation".equals(c.title())))
            jdbc.update("UPDATE ai_chat_conversations SET title = ? WHERE id = ?", TopicTutorPrompt.title(content), id);
        jdbc.update("UPDATE ai_chat_conversations SET updated_at = ? WHERE id = ?", Timestamp.from(Instant.now()), id);
        return new SendResult(message(userId), message(botId));
    }

    /* ---------------------------------------------------------------- helpers */

    private Conversation conversation(long id) {
        List<Conversation> l = jdbc.query("SELECT c.*, (SELECT COUNT(*) FROM ai_chat_messages m WHERE m.conversation_id = c.id) msg_count " +
            "FROM ai_chat_conversations c WHERE c.id = ?", CONV, id);
        if (l.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversation not found");
        return l.get(0);
    }

    private List<Message> messages(long convId) {
        return jdbc.query("SELECT * FROM ai_chat_messages WHERE conversation_id = ? ORDER BY id", MSG, convId);
    }

    private Message message(long id) {
        return jdbc.queryForObject("SELECT * FROM ai_chat_messages WHERE id = ?", MSG, id);
    }

    private long insertMessage(long convId, String role, String content) {
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO ai_chat_messages (conversation_id, role, content, created_at) VALUES (?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, convId); ps.setString(2, role); ps.setString(3, content); ps.setTimestamp(4, Timestamp.from(Instant.now()));
            return ps;
        }, kh);
        return Objects.requireNonNull(kh.getKey()).longValue();
    }

    static String depth(String d) {
        String s = d == null ? "DEEP_DIVE" : d.trim().toUpperCase(Locale.ROOT);
        return DEPTHS.contains(s) ? s : "DEEP_DIVE";
    }

    private static String cut(String s, int max) { return s.length() > max ? s.substring(0, max) : s; }

    private static final RowMapper<Conversation> CONV = (rs, i) -> {
        long tid = rs.getLong("topic_id");
        Long topicId = rs.wasNull() ? null : tid;
        return new Conversation(rs.getLong("id"), topicId, rs.getString("topic_name"), rs.getString("focus"),
            rs.getString("depth"), rs.getString("title"), rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant(), rs.getInt("msg_count"));
    };

    private static final RowMapper<Message> MSG = (rs, i) -> new Message(rs.getLong("id"), rs.getLong("conversation_id"),
        rs.getString("role"), rs.getString("content"), rs.getTimestamp("created_at").toInstant());
}
