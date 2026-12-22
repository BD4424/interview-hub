-- V7: answer replacement audit, daily task planner, topic AI chat.
-- No foreign keys to existing tables on purpose (avoids id-type mismatches with V1-V6).

-- 1) Every time a bank answer is replaced by an AI model answer, the old one is kept here (undo-able).
CREATE TABLE question_answer_history (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    question_id      BIGINT       NOT NULL,
    previous_answer  LONGTEXT     NULL,
    new_answer       LONGTEXT     NOT NULL,
    source           VARCHAR(40)  NOT NULL,          -- AI_MODEL_ANSWER
    context          VARCHAR(60)  NULL,              -- MOCK_TEST / INTERVIEW_SESSION / PRACTICE ...
    context_ref_id   BIGINT       NULL,
    created_at       DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reverted_at      DATETIME(6)  NULL,
    INDEX idx_qah_question (question_id, created_at)
);

-- 2) Planner
CREATE TABLE planner_settings (
    id                INT PRIMARY KEY,
    daily_target_pct  INT NOT NULL DEFAULT 80
);
INSERT INTO planner_settings (id, daily_target_pct) VALUES (1, 80);

CREATE TABLE task_templates (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    title          VARCHAR(200) NOT NULL,
    category       VARCHAR(60)  NOT NULL DEFAULT 'General',
    priority       VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM',
    estimate_min   INT          NULL,
    created_at     DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_template_title (title)
);

CREATE TABLE planned_tasks (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    title           VARCHAR(200) NOT NULL,
    category        VARCHAR(60)  NOT NULL DEFAULT 'General',
    task_date       DATE         NOT NULL,
    priority        VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM',      -- HIGH / MEDIUM / LOW
    status          VARCHAR(15)  NOT NULL DEFAULT 'TODO',        -- TODO / IN_PROGRESS / PARTIAL / DONE / SKIPPED
    progress_pct    INT          NOT NULL DEFAULT 0,
    estimate_min    INT          NULL,
    actual_min      INT          NULL,
    notes           VARCHAR(1000) NULL,
    sort_order      INT          NOT NULL DEFAULT 0,
    carried_from_id BIGINT       NULL,
    carried_over    BOOLEAN      NOT NULL DEFAULT FALSE,          -- true = moved forward, no longer "open"
    completed_at    DATETIME(6)  NULL,
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    INDEX idx_task_date (task_date),
    INDEX idx_task_title (title)
);

-- 3) Topic AI chat
CREATE TABLE ai_chat_conversations (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    topic_id    BIGINT       NULL,
    topic_name  VARCHAR(120) NOT NULL,
    focus       VARCHAR(300) NULL,
    depth       VARCHAR(15)  NOT NULL DEFAULT 'DEEP_DIVE',       -- STANDARD / DEEP_DIVE / INTERVIEW
    title       VARCHAR(200) NOT NULL,
    created_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_chat_topic (topic_id, updated_at)
);

CREATE TABLE ai_chat_messages (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id  BIGINT      NOT NULL,
    role             VARCHAR(10) NOT NULL,                       -- user / assistant
    content          LONGTEXT    NOT NULL,
    created_at       DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_msg_conv (conversation_id, id),
    CONSTRAINT fk_msg_conv FOREIGN KEY (conversation_id) REFERENCES ai_chat_conversations (id) ON DELETE CASCADE
);
