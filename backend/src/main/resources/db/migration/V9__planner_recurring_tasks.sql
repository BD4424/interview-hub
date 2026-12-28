-- V9: repeating planner tasks (every day / chosen weekdays).
-- A recurrence is a rule; each day it applies to gets a normal planned_tasks row (created on demand),
-- so completion, partial progress and insights work exactly like one-off tasks.

CREATE TABLE task_recurrences (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  title         VARCHAR(200) NOT NULL,
  category      VARCHAR(60) DEFAULT 'General' NOT NULL,
  priority      VARCHAR(10) DEFAULT 'MEDIUM' NOT NULL,
  estimate_min  INT,
  notes         VARCHAR(1000),
  days_mask     INT NOT NULL,                 -- bit 0 = Monday ... bit 6 = Sunday; 127 = every day
  start_date    DATE NOT NULL,
  end_date      DATE,                         -- null = repeats until stopped
  created_at    DATETIME(6) NOT NULL
);

ALTER TABLE planned_tasks ADD COLUMN recurrence_id BIGINT;
CREATE UNIQUE INDEX uk_task_recurrence_day ON planned_tasks (recurrence_id, task_date);

-- Days where you deleted a repeating task's occurrence, so it is not re-created.
CREATE TABLE task_recurrence_skips (
  recurrence_id  BIGINT NOT NULL,
  task_date      DATE NOT NULL,
  CONSTRAINT pk_task_recurrence_skips PRIMARY KEY (recurrence_id, task_date)
);
